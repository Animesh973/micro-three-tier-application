
package com.veridox.service;

import com.veridox.exception.AppException;
import com.veridox.model.Contract;
import com.veridox.model.User;
import com.veridox.repository.ContractRepository;
import com.veridox.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ContractService {

    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;
    private static final int MAX_PAGES = 15;

    private static final List<String> VISIBLE_STATUSES =
            List.of("PROCESSING", "COMPLETED", "FAILED");

    private final ContractRepository contractRepository;
    private final UserRepository userRepository;
    private final PdfService pdfService;
    private final RateLimitingService rateLimitingService;
    private final PdfStorageService pdfStorageService;
    private final ContractAnalysisWorker analysisWorker;
    private final AiAnalysis aiAnalysis;

    public ContractService(
            ContractRepository contractRepository,
            UserRepository userRepository,
            PdfService pdfService,
            RateLimitingService rateLimitingService,
            PdfStorageService pdfStorageService,
            ContractAnalysisWorker analysisWorker,
            AiAnalysis aiAnalysis) {

        this.contractRepository = contractRepository;
        this.userRepository = userRepository;
        this.pdfService = pdfService;
        this.rateLimitingService = rateLimitingService;
        this.pdfStorageService = pdfStorageService;
        this.analysisWorker = analysisWorker;
        this.aiAnalysis = aiAnalysis;
    }

    public Contract startAnalysis(
            MultipartFile file,
            String username,
            String jurisdiction,
            String contractType) throws IOException {

        if (file == null || file.isEmpty()) {
            throw new AppException("Please upload a PDF file.");
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new AppException("PDF file cannot exceed 20 MB.");
        }

        String originalFilename = file.getOriginalFilename();

        if (originalFilename == null ||
                !originalFilename.toLowerCase().endsWith(".pdf")) {
            throw new AppException("Only PDF files are supported.");
        }

        byte[] fileBytes = file.getBytes();

        // Validate PDF and check page count before consuming the upload limit.
        int pageCount = pdfService.getPageCount(fileBytes);

        if (pageCount <= 0) {
            throw new AppException("The uploaded PDF contains no pages.");
        }

        if (pageCount > MAX_PAGES) {
            throw new AppException(
                    "PDF cannot contain more than 15 pages."
            );
        }

        if (!rateLimitingService.tryConsume(username)) {
            throw new AppException(
                    "Upload limit reached. Please try again later."
            );
        }

        String contractId = UUID.randomUUID().toString();
        boolean contractSaved = false;

        try {
            // Store original PDF in S3.
            String pdfKey = pdfStorageService.store(
                    contractId,
                    fileBytes
            );

            // Store only metadata and S3 key in DynamoDB.
            Contract contract = new Contract();

            contract.setId(contractId);
            contract.setOwnerUsername(username);
            contract.setFilename(originalFilename);
            contract.setUploadDate(LocalDateTime.now().toString());
            contract.setJurisdiction(jurisdiction);
            contract.setContractType(contractType);
            contract.setStatus("PROCESSING");
            contract.setAnalysisProgress(0);
            contract.setFileSize(file.getSize());
            contract.setPageCount(pageCount);
            contract.setPdfS3Key(pdfKey);

            Contract savedContract = contractRepository.save(contract);
            contractSaved = true;

            // Process through a separate Spring bean.
            analysisWorker.processAsync(contractId);

            return savedContract;

        } catch (Exception exception) {

            if (contractSaved) {
                contractRepository.deleteById(contractId);
            }

            try {
                pdfStorageService.deleteContractObjects(contractId);
            } catch (Exception cleanupException) {
                // Preserve the original failure.
            }

            rateLimitingService.refundToken(username);

            throw new AppException(
                    "Unable to start contract analysis: "
                            + exception.getMessage()
            );
        }
    }

    // Existing controller expects Optional<Contract>.
    public Optional<Contract> getContractById(
            String contractId,
            String username) {

        Optional<Contract> optionalContract =
                contractRepository.findById(contractId);

        if (optionalContract.isEmpty()) {
            return Optional.empty();
        }

        Contract contract = optionalContract.get();

        if (!isAdmin(username) &&
                !username.equals(contract.getOwnerUsername())) {
            return Optional.empty();
        }

        // Load content from S3 only when a full contract is requested.
        if (contract.getExtractedTextS3Key() != null) {
            contract.setRawText(
                    pdfStorageService.loadText(
                            contract.getExtractedTextS3Key()
                    )
            );
        }

        if (contract.getAnalysisS3Key() != null) {
            contract.setAnalysisJson(
                    pdfStorageService.loadText(
                            contract.getAnalysisS3Key()
                    )
            );
        }

        return Optional.of(contract);
    }

    public List<Contract> getAllContracts(String username) {

        if (isAdmin(username)) {
            return contractRepository.findByStatusIn(
                    VISIBLE_STATUSES
            );
        }

        return contractRepository.findByOwnerUsernameAndStatusIn(
                username,
                VISIBLE_STATUSES
        );
    }

    public byte[] getStoredPdf(
            String contractId,
            String username) {

        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() ->
                        new AppException("Contract not found.")
                );

        if (!isAdmin(username) &&
                !username.equals(contract.getOwnerUsername())) {
            throw new AppException(
                    "You are not authorized to download this PDF."
            );
        }

        if (contract.getPdfS3Key() == null) {
            throw new AppException("PDF file is not available.");
        }

        return pdfStorageService.loadByKey(
                contract.getPdfS3Key()
        );
    }

    public String chatWithAi(
            String question,
            String contractId,
            String conversationId,
            String username) {

        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() ->
                        new AppException("Contract not found.")
                );

        if (!isAdmin(username) &&
                !username.equals(contract.getOwnerUsername())) {
            throw new AppException(
                    "You are not authorized to access this contract."
            );
        }

        if (!"COMPLETED".equalsIgnoreCase(contract.getStatus())) {
            throw new AppException(
                    "Contract analysis is not completed yet."
            );
        }

        if (contract.getExtractedTextS3Key() == null) {
            throw new AppException(
                    "Extracted contract text is not available."
            );
        }

        String contractText = pdfStorageService.loadText(
                contract.getExtractedTextS3Key()
        );

        return aiAnalysis.chatWithAI(
                question,
                contractText,
                conversationId,
                username
        );
    }

    public void deleteContract(
            String contractId,
            String username) {

        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() ->
                        new AppException("Contract not found.")
                );

        if (!isAdmin(username) &&
                !username.equals(contract.getOwnerUsername())) {
            throw new AppException(
                    "You are not authorized to delete this contract."
            );
        }

        // Delete S3 content before deleting DynamoDB metadata.
        pdfStorageService.deleteContractObjects(contractId);

        contractRepository.deleteById(contractId);
    }

    public void deleteAllContractsForUser(String username) {

        List<Contract> contracts =
                contractRepository.findByOwnerUsername(username);

        for (Contract contract : contracts) {

            pdfStorageService.deleteContractObjects(
                    contract.getId()
            );

            contractRepository.deleteById(
                    contract.getId()
            );
        }
    }

    private boolean isAdmin(String username) {

        User user = userRepository.findByUsername(username)
                .orElse(null);

        if (user == null || user.getRole() == null) {
            return false;
        }

        return "ADMIN".equalsIgnoreCase(user.getRole())
                || "ROLE_ADMIN".equalsIgnoreCase(user.getRole());
    }
}
