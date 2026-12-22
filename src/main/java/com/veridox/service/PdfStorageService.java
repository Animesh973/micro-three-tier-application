
package com.veridox.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.nio.charset.StandardCharsets;

@Service
public class PdfStorageService {

    private final S3Client s3Client;
    private final String bucketName;

    public PdfStorageService(
            S3Client s3Client,
            @Value("${app.pdf.s3-bucket}") String bucketName) {

        this.s3Client = s3Client;
        this.bucketName = bucketName;
    }

    public String store(String contractId, byte[] pdfBytes) {

        String key = "contracts/" + validateContractId(contractId)
                + "/original.pdf";

        putObject(key, pdfBytes, "application/pdf");

        return key;
    }

    public byte[] load(String contractId) {
        String key = "contracts/" + validateContractId(contractId)
                + "/original.pdf";

        return loadByKey(key);
    }

    public byte[] loadByKey(String key) {
        validateKey(key);

        return s3Client.getObjectAsBytes(
                GetObjectRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .build()
        ).asByteArray();
    }

    public String storeText(String contractId, String text) {

        String key = "contracts/" + validateContractId(contractId)
                + "/extracted.txt";

        putObject(
                key,
                text.getBytes(StandardCharsets.UTF_8),
                "text/plain; charset=utf-8"
        );

        return key;
    }

    public String loadText(String key) {
        return new String(loadByKey(key), StandardCharsets.UTF_8);
    }

    public String storeAnalysis(String contractId, String analysis) {

        String key = "contracts/" + validateContractId(contractId)
                + "/analysis.json";

        putObject(
                key,
                analysis.getBytes(StandardCharsets.UTF_8),
                "application/json"
        );

        return key;
    }

    public void deleteContractObjects(String contractId) {

        String prefix = "contracts/" + validateContractId(contractId) + "/";

        for (String suffix : new String[]{
                "original.pdf",
                "extracted.txt",
                "analysis.json"
        }) {
            s3Client.deleteObject(
                    DeleteObjectRequest.builder()
                            .bucket(bucketName)
                            .key(prefix + suffix)
                            .build()
            );
        }
    }

    public void deleteObject(String key) {
        validateKey(key);

        s3Client.deleteObject(
                DeleteObjectRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .build()
        );
    }

    private void putObject(
            String key,
            byte[] content,
            String contentType) {

        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(bucketName)
                        .key(key)
                        .contentType(contentType)
                        .build(),
                RequestBody.fromBytes(content)
        );
    }

    private String validateContractId(String contractId) {
        if (contractId == null ||
                !contractId.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException(
                    "Invalid contract ID"
            );
        }

        return contractId;
    }

    private void validateKey(String key) {
        if (key == null ||
                key.isBlank() ||
                key.startsWith("/") ||
                key.contains("..")) {
            throw new IllegalArgumentException(
                    "Invalid S3 object key"
            );
        }
    }
}
