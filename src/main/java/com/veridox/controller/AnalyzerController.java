
package com.veridox.controller;

import com.veridox.dto.ChatRequest;
import com.veridox.exception.ContractNotFoundException;
import com.veridox.model.Contract;
import com.veridox.service.ContractService;
import com.veridox.service.PdfReportService;
import com.veridox.service.RateLimitingService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/contracts")
public class AnalyzerController {

    private final ContractService contractService;
    private final PdfReportService pdfReportService;
    private final RateLimitingService rateLimitingService;

    public AnalyzerController(
            ContractService contractService,
            PdfReportService pdfReportService,
            RateLimitingService rateLimitingService) {

        this.contractService = contractService;
        this.pdfReportService = pdfReportService;
        this.rateLimitingService = rateLimitingService;
    }

    // Get all contracts belonging to the current user.
    // Admin users can see all contracts.
    @GetMapping
    public ResponseEntity<List<Contract>> getAllContracts(
            Principal principal) {

        return ResponseEntity.ok(
                contractService.getAllContracts(principal.getName())
        );
    }

    // Get one contract with its analysis content.
    @GetMapping("/{id}")
    public ResponseEntity<Contract> getContractById(
            @PathVariable String id,
            Principal principal) {

        return contractService.getContractById(
                id,
                principal.getName()
        ).map(ResponseEntity::ok)
         .orElse(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
    }

    // Download generated analysis report.
    @GetMapping("/{id}/download-report")
    public ResponseEntity<byte[]> downloadReport(
            @PathVariable String id,
            Principal principal) throws IOException {

        Contract contract = contractService.getContractById(
                id,
                principal.getName()
        ).orElseThrow(() ->
                new ContractNotFoundException(
                        "Contract not found or access denied."
                )
        );

        if (!"COMPLETED".equalsIgnoreCase(contract.getStatus())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }

        byte[] pdfBytes =
                pdfReportService.generateContractReport(contract);

        String safeFilename = contract.getFilename()
                .replaceAll("[^A-Za-z0-9._-]", "_");

        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"Analysis_Report_"
                                + safeFilename + ".pdf\""
                )
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdfBytes);
    }

    // Download original PDF from S3.
    @GetMapping("/{id}/download-pdf")
    public ResponseEntity<byte[]> downloadPdf(
            @PathVariable String id,
            Principal principal) {

        Contract contract = contractService.getContractById(
                id,
                principal.getName()
        ).orElseThrow(() ->
                new ContractNotFoundException(
                        "Contract not found or access denied."
                )
        );

        byte[] pdfBytes = contractService.getStoredPdf(
                contract.getId(),
                principal.getName()
        );

        String safeFilename = contract.getFilename()
                .replaceAll("[^A-Za-z0-9._-]", "_");

        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + safeFilename + "\""
                )
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdfBytes);
    }

    // Get the current user's upload limit.
    @GetMapping("/rate-limit")
    public ResponseEntity<Map<String, Object>> getRateLimit(
            Principal principal) {

        String username = principal.getName();

        long remaining =
                rateLimitingService.getRemainingTokens(username);

        long waitForRefillMs =
                rateLimitingService.getTimeUntilRefill(username);

        return ResponseEntity.ok(
                Map.of(
                        "remaining", remaining,
                        "isUnlimited", remaining > 100,
                        "resetTime",
                        System.currentTimeMillis() + waitForRefillMs
                )
        );
    }

    // Upload PDF and start asynchronous analysis.
    @PostMapping(
            value = "/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<Contract> uploadContract(
            @RequestParam("file") MultipartFile file,
            Principal principal,
            @RequestParam(
                    value = "jurisdiction",
                    defaultValue = "General"
            ) String jurisdiction,
            @RequestParam(
                    value = "contractType",
                    defaultValue = "General Contract"
            ) String contractType) throws IOException {

        Contract savedContract = contractService.startAnalysis(
                file,
                principal.getName(),
                jurisdiction,
                contractType
        );

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(savedContract);
    }

    // Chat with AI about a completed contract.
    @PostMapping("/chat")
    public ResponseEntity<Map<String, String>> chatWithAI(
            @RequestBody ChatRequest request,
            Principal principal) {

        if (request.getQuestion() == null ||
                request.getQuestion().isBlank()) {

            return ResponseEntity.badRequest().body(
                    Map.of(
                            "response",
                            "Question cannot be empty."
                    )
            );
        }

        if (request.getContractId() == null ||
                request.getContractId().isBlank()) {

            return ResponseEntity.badRequest().body(
                    Map.of(
                            "response",
                            "Contract ID is required."
                    )
            );
        }

        String conversationId = request.getConversationId();

        if (conversationId == null || conversationId.isBlank()) {
            conversationId = UUID.randomUUID().toString();
        }

        String secureConversationId =
                principal.getName() + "_" + conversationId;

        String response = contractService.chatWithAi(
                request.getQuestion(),
                request.getContractId(),
                secureConversationId,
                principal.getName()
        );

        return ResponseEntity.ok(
                Map.of(
                        "response", response,
                        "conversationId", conversationId
                )
        );
    }

    // Get analysis processing status.
    @GetMapping("/{id}/status")
    public ResponseEntity<Map<String, Object>> getContractStatus(
            @PathVariable String id,
            Principal principal) {

        Contract contract = contractService.getContractById(
                id,
                principal.getName()
        ).orElseThrow(() ->
                new ContractNotFoundException(
                        "Contract not found or access denied."
                )
        );

        int progress = contract.getAnalysisProgress() != null
                ? contract.getAnalysisProgress()
                : 0;

        return ResponseEntity.ok(
                Map.of(
                        "status",
                        contract.getStatus() != null
                                ? contract.getStatus()
                                : "UNKNOWN",
                        "id", contract.getId(),
                        "progress", progress
                )
        );
    }

    // Delete contract metadata and its S3 objects.
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, String>> deleteContract(
            @PathVariable String id,
            Principal principal) {

        contractService.deleteContract(
                id,
                principal.getName()
        );

        return ResponseEntity.ok(
                Map.of(
                        "message",
                        "Contract deleted successfully."
                )
        );
    }
}
