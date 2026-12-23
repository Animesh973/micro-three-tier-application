
package com.veridox.model;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbIgnore;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;

@DynamoDbBean
public class Contract {

    private String id;
    private String ownerUsername;
    private String filename;
    private String uploadDate;

    private String pdfS3Key;
    private String extractedTextS3Key;
    private String analysisS3Key;

    // Transient response fields. Actual content is stored in S3.
    private String rawText;
    private String analysisJson;

    private String jurisdiction;
    private String contractType;
    private String status;

    private Integer analysisProgress;
    private Long fileSize;
    private Integer pageCount;

    public Contract() {
    }

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = "owner-upload-date-index")
    public String getOwnerUsername() {
        return ownerUsername;
    }

    public void setOwnerUsername(String ownerUsername) {
        this.ownerUsername = ownerUsername;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    @DynamoDbSecondarySortKey(indexNames = "owner-upload-date-index")
    public String getUploadDate() {
        return uploadDate;
    }

    public void setUploadDate(String uploadDate) {
        this.uploadDate = uploadDate;
    }

    public String getPdfS3Key() {
        return pdfS3Key;
    }

    public void setPdfS3Key(String pdfS3Key) {
        this.pdfS3Key = pdfS3Key;
    }

    public String getExtractedTextS3Key() {
        return extractedTextS3Key;
    }

    public void setExtractedTextS3Key(String extractedTextS3Key) {
        this.extractedTextS3Key = extractedTextS3Key;
    }

    public String getAnalysisS3Key() {
        return analysisS3Key;
    }

    public void setAnalysisS3Key(String analysisS3Key) {
        this.analysisS3Key = analysisS3Key;
    }

    @DynamoDbIgnore
    public String getRawText() {
        return rawText;
    }

    public void setRawText(String rawText) {
        this.rawText = rawText;
    }

    @DynamoDbIgnore
    public String getAnalysisJson() {
        return analysisJson;
    }

    public void setAnalysisJson(String analysisJson) {
        this.analysisJson = analysisJson;
    }

    @DynamoDbIgnore
    public String getExtractedText() {
        return rawText;
    }

    public String getJurisdiction() {
        return jurisdiction;
    }

    public void setJurisdiction(String jurisdiction) {
        this.jurisdiction = jurisdiction;
    }

    public String getContractType() {
        return contractType;
    }

    public void setContractType(String contractType) {
        this.contractType = contractType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getAnalysisProgress() {
        return analysisProgress;
    }

    public void setAnalysisProgress(Integer analysisProgress) {
        this.analysisProgress = analysisProgress;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public Integer getPageCount() {
        return pageCount;
    }

    public void setPageCount(Integer pageCount) {
        this.pageCount = pageCount;
    }
}
