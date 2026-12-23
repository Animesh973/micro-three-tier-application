
package com.veridox.model;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbAttribute;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbIgnore;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

import java.time.LocalDateTime;

@DynamoDbBean
public class User {

    private String id;
    private String username;
    private String usernameNormalized;
    private String email;
    private String emailNormalized;
    private String password;
    private String role;
    private String otp;
    private String otpExpiryTime;
    private String snsSubscriptionArn;
    private boolean verified;

    public User() {
    }

    public User(
            String id,
            String username,
            String email,
            String password,
            String role,
            String otp,
            LocalDateTime otpExpiryTime,
            boolean isVerified) {

        this.id = id;
        this.username = username;
        this.usernameNormalized = normalize(username);
        this.email = email;
        this.emailNormalized = normalize(email);
        this.password = password;
        this.role = role;
        this.otp = otp;
        this.otpExpiryTime = otpExpiryTime != null
                ? otpExpiryTime.toString()
                : null;
        this.verified = isVerified;
    }

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
        this.usernameNormalized = normalize(username);
    }

    @DynamoDbAttribute("usernameLower")
    @DynamoDbSecondaryPartitionKey(indexNames = "username-index")
    public String getUsernameNormalized() {
        return usernameNormalized;
    }

    public void setUsernameNormalized(String usernameNormalized) {
        this.usernameNormalized = usernameNormalized;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
        this.emailNormalized = normalize(email);
    }

    @DynamoDbAttribute("emailLower")
    @DynamoDbSecondaryPartitionKey(indexNames = "email-index")
    public String getEmailNormalized() {
        return emailNormalized;
    }

    public void setEmailNormalized(String emailNormalized) {
        this.emailNormalized = emailNormalized;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getOtp() {
        return otp;
    }

    public void setOtp(String otp) {
        this.otp = otp;
    }

    @DynamoDbIgnore
    public LocalDateTime getOtpExpiryTime() {
        return otpExpiryTime == null
                ? null
                : LocalDateTime.parse(otpExpiryTime);
    }

    public void setOtpExpiryTime(LocalDateTime expiryTime) {
        this.otpExpiryTime = expiryTime == null
                ? null
                : expiryTime.toString();
    }

    @DynamoDbAttribute("otpExpiryTime")
    public String getOtpExpiryTimeValue() {
        return otpExpiryTime;
    }

    public void setOtpExpiryTimeValue(String value) {
        this.otpExpiryTime = value;
    }

    public String getSnsSubscriptionArn() {
        return snsSubscriptionArn;
    }

    public void setSnsSubscriptionArn(String arn) {
        this.snsSubscriptionArn = arn;
    }

    public boolean isVerified() {
        return verified;
    }

    public void setVerified(boolean verified) {
        this.verified = verified;
    }

    private static String normalize(String value) {
        return value == null
                ? null
                : value.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
