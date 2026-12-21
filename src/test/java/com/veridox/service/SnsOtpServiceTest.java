package com.veridox.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicRequest;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicResponse;
import software.amazon.awssdk.services.sns.model.GetSubscriptionAttributesRequest;
import software.amazon.awssdk.services.sns.model.GetSubscriptionAttributesResponse;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.SetSubscriptionAttributesRequest;
import software.amazon.awssdk.services.sns.model.SubscribeRequest;
import software.amazon.awssdk.services.sns.model.SubscribeResponse;
import software.amazon.awssdk.services.sns.model.Subscription;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SnsOtpServiceTest {

    private static final String TOPIC_ARN = "arn:aws:sns:ap-southeast-2:123456789012:veridox-dev-otp";

    private SnsClient snsClient;
    private SnsOtpService snsOtpService;

    @BeforeEach
    void setUp() {
        snsClient = mock(SnsClient.class);
        snsOtpService = new SnsOtpService(snsClient, new ObjectMapper(), TOPIC_ARN);
    }

    @Test
    void createsEmailSubscriptionWithUserSpecificFilter() throws Exception {
        when(snsClient.listSubscriptionsByTopic(any(ListSubscriptionsByTopicRequest.class)))
                .thenReturn(ListSubscriptionsByTopicResponse.builder().build());
        when(snsClient.subscribe(any(SubscribeRequest.class)))
                .thenReturn(SubscribeResponse.builder().subscriptionArn("PendingConfirmation").build());

        String subscriptionArn = snsOtpService.ensureEmailSubscription("alice@example.com", "user-123", null);

        assertNull(subscriptionArn);
        ArgumentCaptor<SubscribeRequest> requestCaptor = ArgumentCaptor.forClass(SubscribeRequest.class);
        verify(snsClient).subscribe(requestCaptor.capture());
        SubscribeRequest request = requestCaptor.getValue();
        assertEquals("email", request.protocol());
        assertEquals("alice@example.com", request.endpoint());
        assertEquals(TOPIC_ARN, request.topicArn());

        JsonNode filter = new ObjectMapper().readTree(request.attributes().get("FilterPolicy"));
        assertEquals("user-123", filter.get("userId").get(0).asText());
        assertEquals("MessageAttributes", request.attributes().get("FilterPolicyScope"));
    }

    @Test
    void refusesPendingSubscriptionAndDoesNotPublishOtp() {
        when(snsClient.listSubscriptionsByTopic(any(ListSubscriptionsByTopicRequest.class)))
                .thenReturn(ListSubscriptionsByTopicResponse.builder()
                        .subscriptions(Subscription.builder()
                                .protocol("email")
                                .endpoint("alice@example.com")
                                .subscriptionArn("PendingConfirmation")
                                .build())
                        .build());

        assertNull(snsOtpService.ensureEmailSubscription("alice@example.com", "user-123", null));
        verify(snsClient, never()).publish(any(PublishRequest.class));
        verify(snsClient, never()).setSubscriptionAttributes(any(SetSubscriptionAttributesRequest.class));
    }

    @Test
    void publishesOtpWithTheMatchingUserIdMessageAttribute() {
        when(snsClient.listSubscriptionsByTopic(any(ListSubscriptionsByTopicRequest.class)))
                .thenReturn(ListSubscriptionsByTopicResponse.builder()
                        .subscriptions(Subscription.builder()
                                .protocol("email")
                                .endpoint("alice@example.com")
                                .subscriptionArn(TOPIC_ARN + ":subscription-id")
                                .build())
                        .build());

        assertEquals(TOPIC_ARN + ":subscription-id",
                snsOtpService.ensureEmailSubscription("alice@example.com", "user-123", null));
        snsOtpService.publishOtpEmail("user-123", "123456");

        ArgumentCaptor<PublishRequest> requestCaptor = ArgumentCaptor.forClass(PublishRequest.class);
        verify(snsClient).publish(requestCaptor.capture());
        PublishRequest request = requestCaptor.getValue();
        assertEquals(TOPIC_ARN, request.topicArn());
        assertTrue(request.message().contains("123456"));
        assertEquals("user-123", request.messageAttributes().get("userId").stringValue());
        assertEquals("String", request.messageAttributes().get("userId").dataType());
        verify(snsClient, times(2)).setSubscriptionAttributes(any(SetSubscriptionAttributesRequest.class));
    }

    @Test
    void reusesPersistedSubscriptionArnWithoutListingEveryTopicSubscriber() {
        String subscriptionArn = TOPIC_ARN + ":subscription-id";
        when(snsClient.getSubscriptionAttributes(any(GetSubscriptionAttributesRequest.class)))
                .thenReturn(GetSubscriptionAttributesResponse.builder().build());

        assertEquals(subscriptionArn,
                snsOtpService.ensureEmailSubscription("alice@example.com", "user-123", subscriptionArn));

        verify(snsClient, never()).listSubscriptionsByTopic(any(ListSubscriptionsByTopicRequest.class));
        verify(snsClient).getSubscriptionAttributes(GetSubscriptionAttributesRequest.builder()
                .subscriptionArn(subscriptionArn)
                .build());
    }
}
