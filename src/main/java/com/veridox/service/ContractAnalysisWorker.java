
package com.veridox.service;

import com.veridox.model.Contract;
import com.veridox.repository.ContractRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class ContractAnalysisWorker {

    private static final Logger logger =
            LoggerFactory.getLogger(ContractAnalysisWorker.class);

    private final ContractRepository contractRepository;
    private final PdfService pdfService;
    private final PdfStorageService pdfStorageService;
    private final AiAnalysis aiAnalysis;
    private final RateLimitingService rateLimitingService;

    public ContractAnalysisWorker(
            ContractRepository contractRepository,
            PdfService pdfService,
            PdfStorageService pdfStorageService,
            AiAnalysis aiAnalysis,
            RateLimitingService rateLimitingService) {

        this.contractRepository = contractRepository;
        this.pdfService = pdfService;
        this.pdfStorageService = pdfStorageService;
        this.aiAnalysis = aiAnalysis;
        this.rateLimitingService = rateLimitingService;
    }

    @Async
    public void processAsync(String contractId) {

        Contract contract = contractRepository.findById(contractId)
                .orElse(null);

        if (contract == null) {
            logger.warn("Contract {} not found for analysis.", contractId);
            return;
        }

        try {
            updateProgress(contract, 10);

            // Retrieve original PDF from S3.
            byte[] pdfBytes = pdfStorageService.loadByKey(
                    contract.getPdfS3Key()
            );

            updateProgress(contract, 30);

            // Extract text, including OCR when necessary.
            String extractedText =
                    pdfService.extractTextFromBytes(pdfBytes);

            if (extractedText == null || extractedText.isBlank()) {
                throw new IllegalStateException(
                        "No readable text could be extracted from the PDF."
                );
            }

            // Store extracted text in S3.
            String textKey = pdfStorageService.storeText(
                    contractId,
                    extractedText
            );

            contract.setExtractedTextS3Key(textKey);
            updateProgress(contract, 60);

            // Perform AI contract analysis.
            String analysis = aiAnalysis.AnalysisContract(
                    extractedText,
                    contract.getJurisdiction(),
                    contract.getContractType()
            );

            if (analysis == null || analysis.isBlank()) {
                throw new IllegalStateException(
                        "AI analysis returned an empty result."
                );
            }

            // Store AI analysis JSON in S3.
            String analysisKey = pdfStorageService.storeAnalysis(
                    contractId,
                    analysis
            );

            contract.setAnalysisS3Key(analysisKey);
            contract.setStatus("COMPLETED");
            contract.setAnalysisProgress(100);

            contractRepository.save(contract);

            logger.info(
                    "Contract analysis completed for contract {}",
                    contractId
            );

        } catch (Exception exception) {

            logger.error(
                    "Contract analysis failed for contract {}",
                    contractId,
                    exception
            );

            try {
                contract.setStatus("FAILED");
                contract.setAnalysisProgress(0);
                contractRepository.save(contract);

                rateLimitingService.refundToken(
                        contract.getOwnerUsername()
                );

            } catch (Exception updateException) {
                logger.error(
                        "Unable to update failed contract {}",
                        contractId,
                        updateException
                );
            }
        }
    }

    private void updateProgress(
            Contract contract,
            int progress) {

        contract.setAnalysisProgress(progress);
        contractRepository.save(contract);
    }
}
