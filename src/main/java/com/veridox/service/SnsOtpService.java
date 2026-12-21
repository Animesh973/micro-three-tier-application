package com.veridox.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veridox.exception.AppException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicRequest;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicResponse;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;
import software.amazon.awssdk.services.sns.model.NotFoundException;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.SetSubscriptionAttributesRequest;
import software.amazon.awssdk.services.sns.model.SubscribeRequest;
import software.amazon.awssdk.services.sns.model.SubscribeResponse;
import software.amazon.awssdk.services.sns.model.Subscription;
import software.amazon.awssdk.services.sns.model.UnsubscribeRequest;
import software.amazon.awssdk.services.sns.model.GetSubscriptionAttributesRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class SnsOtpService {

    private static final String USER_ID_ATTRIBUTE = "userId";

    private final SnsClient snsClient;
    private final ObjectMapper objectMapper;
    private final String otpTopicArn;

    public SnsOtpService(
            SnsClient snsClient,
            ObjectMapper objectMapper,
            @Value("${app.email.sns.otp-topic-arn:}") String otpTopicArn) {
        this.snsClient = snsClient;
        this.objectMapper = objectMapper;
        this.otpTopicArn = otpTopicArn;
    }

    public String ensureEmailSubscription(String email, String userId, String subscriptionArn) {
        String topicArn = requireTopicArn();
        if (isConfirmed(subscriptionArn, topicArn)) {
            try {
                snsClient.getSubscriptionAttributes(GetSubscriptionAttributesRequest.builder()
                        .subscriptionArn(subscriptionArn)
                        .build());
                configureUserFilter(subscriptionArn, userId);
                return subscriptionArn;
            } catch (NotFoundException ignored) {
                // A user may remove the SNS subscription directly; recreate it below.
            }
        }

        Optional<Subscription> existing = findSubscription(topicArn, email);

        if (existing.isEmpty()) {
            SubscribeResponse response = snsClient.subscribe(SubscribeRequest.builder()
                    .topicArn(topicArn)
                    .protocol("email")
                    .endpoint(email)
                    .attributes(subscriptionAttributes(userId))
                    .build());
            String createdSubscriptionArn = response.subscriptionArn();
            if (isConfirmed(createdSubscriptionArn, topicArn)) {
                configureUserFilter(createdSubscriptionArn, userId);
                return createdSubscriptionArn;
            }
            return null;
        }

        Subscription subscription = existing.get();
        if (!isConfirmed(subscription.subscriptionArn(), topicArn)) {
            return null;
        }

        String confirmedSubscriptionArn = subscription.subscriptionArn();
        configureUserFilter(confirmedSubscriptionArn, userId);
        return confirmedSubscriptionArn;
    }

    void publishOtpEmail(String userId, String otp) {
        String message = "Your Veridox verification code is: " + otp
                + "\n\nThis code expires in 1 minute.";
        snsClient.publish(PublishRequest.builder()
                .topicArn(requireTopicArn())
                .subject("Your Veridox OTP")
                .message(message)
                .messageAttributes(Map.of(
                        USER_ID_ATTRIBUTE,
                        MessageAttributeValue.builder()
                                .dataType("String")
                                .stringValue(userId)
                                .build()))
                .build());
    }

    public void unsubscribeEmail(String email, String subscriptionArn) {
        if (isConfirmed(subscriptionArn, otpTopicArn)) {
            snsClient.unsubscribe(UnsubscribeRequest.builder()
                    .subscriptionArn(subscriptionArn)
                    .build());
            return;
        }

        Optional<Subscription> subscription = findSubscription(requireTopicArn(), email);
        if (subscription.isPresent()
                && isConfirmed(subscription.get().subscriptionArn(), otpTopicArn)) {
            snsClient.unsubscribe(UnsubscribeRequest.builder()
                    .subscriptionArn(subscription.get().subscriptionArn())
                    .build());
        }
    }

    private void configureUserFilter(String subscriptionArn, String userId) {
        Map<String, String> attributes = subscriptionAttributes(userId);
        snsClient.setSubscriptionAttributes(SetSubscriptionAttributesRequest.builder()
                .subscriptionArn(subscriptionArn)
                .attributeName("FilterPolicy")
                .attributeValue(attributes.get("FilterPolicy"))
                .build());
        snsClient.setSubscriptionAttributes(SetSubscriptionAttributesRequest.builder()
                .subscriptionArn(subscriptionArn)
                .attributeName("FilterPolicyScope")
                .attributeValue(attributes.get("FilterPolicyScope"))
                .build());
    }

    private Optional<Subscription> findSubscription(String topicArn, String email) {
        String nextToken = null;
        do {
            ListSubscriptionsByTopicRequest.Builder request = ListSubscriptionsByTopicRequest.builder()
                    .topicArn(topicArn);
            if (nextToken != null) {
                request.nextToken(nextToken);
            }

            ListSubscriptionsByTopicResponse response = snsClient.listSubscriptionsByTopic(request.build());
            Optional<Subscription> match = response.subscriptions().stream()
                    .filter(subscription -> "email".equals(subscription.protocol()))
                    .filter(subscription -> email.equalsIgnoreCase(subscription.endpoint()))
                    .findFirst();
            if (match.isPresent()) {
                return match;
            }
            nextToken = response.nextToken();
        } while (nextToken != null);

        return Optional.empty();
    }

    private Map<String, String> subscriptionAttributes(String userId) {
        try {
            String filterPolicy = objectMapper.writeValueAsString(
                    Map.of(USER_ID_ATTRIBUTE, List.of(userId)));
            return Map.of(
                    "FilterPolicy", filterPolicy,
                    "FilterPolicyScope", "MessageAttributes");
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode the SNS OTP subscription filter.", exception);
        }
    }

    private boolean isConfirmed(String subscriptionArn, String topicArn) {
        return subscriptionArn != null && subscriptionArn.startsWith(topicArn + ":");
    }

    private String requireTopicArn() {
        if (otpTopicArn == null || otpTopicArn.isBlank()) {
            throw new AppException("The SNS OTP topic ARN is not configured.");
        }
        return otpTopicArn;
    }
}
