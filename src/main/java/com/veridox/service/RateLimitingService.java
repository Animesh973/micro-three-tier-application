
package com.veridox.service;

import com.veridox.model.User;
import com.veridox.repository.UserRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.time.Instant;
import java.util.Map;

@Service
public class RateLimitingService {

    private static final long USER_LIMIT = 1;
    private static final long WINDOW_SECONDS = 3600;

    private final DynamoDbClient dynamoDbClient;
    private final UserRepository userRepository;
    private final String tableName;

    public RateLimitingService(
            DynamoDbClient dynamoDbClient,
            UserRepository userRepository,
            @Value("${app.dynamodb.rate-limits-table}")
            String tableName) {

        this.dynamoDbClient = dynamoDbClient;
        this.userRepository = userRepository;
        this.tableName = tableName;
    }

    // Atomically allow one upload per user per hour.
    public boolean tryConsume(String username) {

        User user = userRepository.findByUsername(username)
                .orElse(null);

        // Administrators are exempt from the normal user limit.
        if (user != null &&
                "ADMIN".equalsIgnoreCase(user.getRole())) {
            return true;
        }

        long now = Instant.now().getEpochSecond();
        long cutoff = now - WINDOW_SECONDS;

        Map<String, AttributeValue> key = Map.of(
                "username",
                AttributeValue.builder().s(username).build()
        );

        Map<String, AttributeValue> values = Map.of(
                ":now",
                AttributeValue.builder().n(String.valueOf(now)).build(),
                ":cutoff",
                AttributeValue.builder().n(String.valueOf(cutoff)).build()
        );

        UpdateItemRequest request = UpdateItemRequest.builder()
                .tableName(tableName)
                .key(key)
                .updateExpression("SET windowStart = :now")
                .conditionExpression(
                        "attribute_not_exists(windowStart) OR windowStart <= :cutoff"
                )
                .expressionAttributeValues(values)
                .build();

        try {
            dynamoDbClient.updateItem(request);
            return true;

        } catch (ConditionalCheckFailedException ex) {
            return false;
        }
    }

    // Returns the number of uploads currently available.
    public long getRemainingTokens(String username) {

        User user = userRepository.findByUsername(username)
                .orElse(null);

        if (user != null &&
                "ADMIN".equalsIgnoreCase(user.getRole())) {
            return 10000;
        }

        Map<String, AttributeValue> key = Map.of(
                "username",
                AttributeValue.builder().s(username).build()
        );

        GetItemResponse response = dynamoDbClient.getItem(
                GetItemRequest.builder()
                        .tableName(tableName)
                        .key(key)
                        .consistentRead(true)
                        .build()
        );

        if (!response.hasItem() ||
                !response.item().containsKey("windowStart")) {
            return USER_LIMIT;
        }

        long windowStart = Long.parseLong(
                response.item().get("windowStart").n()
        );

        long now = Instant.now().getEpochSecond();

        if (now - windowStart >= WINDOW_SECONDS) {
            return USER_LIMIT;
        }

        return 0;
    }

    // Returns milliseconds until the next upload is available.
    public long getTimeUntilRefill(String username) {

        User user = userRepository.findByUsername(username)
                .orElse(null);

        if (user != null &&
                "ADMIN".equalsIgnoreCase(user.getRole())) {
            return 0;
        }

        Map<String, AttributeValue> key = Map.of(
                "username",
                AttributeValue.builder().s(username).build()
        );

        GetItemResponse response = dynamoDbClient.getItem(
                GetItemRequest.builder()
                        .tableName(tableName)
                        .key(key)
                        .consistentRead(true)
                        .build()
        );

        if (!response.hasItem() ||
                !response.item().containsKey("windowStart")) {
            return 0;
        }

        long windowStart = Long.parseLong(
                response.item().get("windowStart").n()
        );

        long now = Instant.now().getEpochSecond();
        long elapsed = now - windowStart;

        if (elapsed >= WINDOW_SECONDS) {
            return 0;
        }

        return (WINDOW_SECONDS - elapsed) * 1000;
    }

    // Remove a user's rate-limit record when deleting their account.
    public void clearUserRateLimit(String username) {

        Map<String, AttributeValue> key = Map.of(
                "username",
                AttributeValue.builder().s(username).build()
        );

        dynamoDbClient.deleteItem(
                DeleteItemRequest.builder()
                        .tableName(tableName)
                        .key(key)
                        .build()
        );
    }

    // Refund the upload allowance if processing fails.
    public void refundToken(String username) {

        Map<String, AttributeValue> key = Map.of(
                "username",
                AttributeValue.builder().s(username).build()
        );

        try {
            dynamoDbClient.deleteItem(
                    DeleteItemRequest.builder()
                            .tableName(tableName)
                            .key(key)
                            .conditionExpression(
                                    "attribute_exists(windowStart)"
                            )
                            .build()
            );

        } catch (ConditionalCheckFailedException ignored) {
            // No active rate-limit record to refund.
        }
    }
}
