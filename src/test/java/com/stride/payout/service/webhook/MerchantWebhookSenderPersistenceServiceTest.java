package com.stride.payout.service.webhook;

import com.stride.payout.config.WebhookSenderConfig;
import com.stride.payout.enums.MerchantWebhookStatus;
import com.stride.payout.model.MerchantWebhook;
import com.stride.payout.model.MerchantWebhookAttempt;
import com.stride.payout.model.MerchantWebhookEndpoint;
import com.stride.payout.repository.MerchantWebhookAttemptRepository;
import com.stride.payout.repository.MerchantWebhookEndpointRepository;
import com.stride.payout.repository.MerchantWebhookRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MerchantWebhookSenderPersistenceServiceTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-21T10:00:00Z"), ZoneOffset.UTC);

    static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    @Mock
    MerchantWebhookRepository webhooks;

    @Mock
    MerchantWebhookEndpointRepository endpoints;

    @Mock
    MerchantWebhookAttemptRepository attempts;

    WebhookSenderConfig config;

    MerchantWebhookSenderPersistenceService service;

    MerchantWebhook webhook;

    MerchantWebhookEndpoint endpoint;

    @BeforeEach
    void setUp() {
        config = new WebhookSenderConfig();
        service = new MerchantWebhookSenderPersistenceService(webhooks, endpoints, attempts, config, CLOCK);
        webhook = new MerchantWebhook();
        webhook.setId(10L);
        webhook.setEndpointId(20L);
        webhook.setPayoutId(30L);
        webhook.setEventType("PAYOUT_SUCCESS");
        webhook.setIdempotencyKey("payout_success:abc");
        webhook.setPayload("{\"status\":\"SUCCESS\"}");
        webhook.setStatus(MerchantWebhookStatus.PENDING);
        endpoint = new MerchantWebhookEndpoint();
        endpoint.setId(20L);
        endpoint.setUrl("https://merchant.example/webhooks");
    }

    @Nested
    @DisplayName("Claiming the next due webhook reschedules it past the timeout and numbers the attempt from prior tries")
    class Claiming {
        @Test
        void claimNextReturnsEmptyWhenNothingIsDue() {
            when(webhooks.findNextDue(NOW)).thenReturn(List.of());

            assertThat(service.claimNext()).isEmpty();
        }

        @Test
        void claimNextReschedulesPastTimeoutAndCarriesThePayoutId() {
            when(webhooks.findNextDue(NOW)).thenReturn(List.of(webhook));
            when(endpoints.findById(20L)).thenReturn(Optional.of(endpoint));
            when(attempts.countByMerchantWebhookId(10L)).thenReturn(0);

            var claim = service.claimNext().orElseThrow();

            assertThat(claim.getWebhookId()).isEqualTo(10L);
            assertThat(claim.getIdempotencyKey()).isEqualTo("payout_success:abc");
            assertThat(claim.getEventType()).isEqualTo("PAYOUT_SUCCESS");
            assertThat(claim.getPayload()).isEqualTo("{\"status\":\"SUCCESS\"}");
            assertThat(claim.getEndpointUrl()).isEqualTo("https://merchant.example/webhooks");
            assertThat(claim.getNextAttemptNo()).isEqualTo((short) 1);
            assertThat(claim.getPayoutId()).isEqualTo(30L);
            var saved = ArgumentCaptor.forClass(MerchantWebhook.class);
            verify(webhooks).save(saved.capture());
            assertThat(saved.getValue().getNextAttemptAt())
                    .isEqualTo(NOW.plus(config.getTimeout()).plus(config.getClaimMargin()));
        }

        @Test
        void claimNextComputesAttemptNoFromPriorTries() {
            when(webhooks.findNextDue(NOW)).thenReturn(List.of(webhook));
            when(endpoints.findById(20L)).thenReturn(Optional.of(endpoint));
            when(attempts.countByMerchantWebhookId(10L)).thenReturn(2);

            assertThat(service.claimNext().orElseThrow().getNextAttemptNo()).isEqualTo((short) 3);
        }
    }

    @Nested
    @DisplayName("Each attempt is recorded: success marks the webhook delivered, a failure retries on the configured schedule (reusing its last delay) until the final attempt marks it dead, and a stale completion is discarded")
    class Completion {
        @Test
        void successfulAttemptIsRecordedAndMarksDelivered() {
            when(webhooks.markDelivered(10L, NOW)).thenReturn(1);
            var claim = ClaimedWebhook.builder().webhookId(10L).nextAttemptNo((short) 1).build();
            var result = WebhookDeliveryResult.builder().httpStatus((short) 200).responseMs(150).build();

            service.recordAttempt(claim, result);

            var attempt = ArgumentCaptor.forClass(MerchantWebhookAttempt.class);
            verify(attempts).save(attempt.capture());
            assertThat(attempt.getValue().getMerchantWebhookId()).isEqualTo(10L);
            assertThat(attempt.getValue().getAttemptNo()).isEqualTo((short) 1);
            assertThat(attempt.getValue().getHttpStatus()).isEqualTo((short) 200);
            verify(webhooks).markDelivered(10L, NOW);
            verify(webhooks, never()).markFailedForRetry(any(), any(), any(), any());
            verify(webhooks, never()).markDead(any(), any(), any());
        }

        @Test
        void failedAttemptBelowMaxRetriesWithScheduledDelay() {
            when(webhooks.markFailedForRetry(eq(10L), any(), any(), eq(NOW))).thenReturn(1);
            var claim = ClaimedWebhook.builder().webhookId(10L).nextAttemptNo((short) 1).build();
            var result = WebhookDeliveryResult.builder().httpStatus((short) 500).responseMs(300)
                    .errorMessage("Internal Server Error").build();

            service.recordAttempt(claim, result);

            verify(webhooks).markFailedForRetry(10L, "Delivery failed; retry scheduled: HTTP 500: Internal Server Error",
                    NOW.plus(Duration.ofSeconds(3)), NOW);
            verify(webhooks, never()).markDead(any(), any(), any());
        }

        @Test
        void retryDelayReusesLastScheduleEntryPastItsLength() {
            when(webhooks.markFailedForRetry(eq(10L), any(), any(), eq(NOW))).thenReturn(1);
            var claim = ClaimedWebhook.builder().webhookId(10L).nextAttemptNo((short) 5).build();
            var result = WebhookDeliveryResult.builder().httpStatus((short) 500).responseMs(300).build();

            service.recordAttempt(claim, result);

            verify(webhooks).markFailedForRetry(10L, "Delivery failed; retry scheduled: HTTP 500", NOW.plus(Duration.ofSeconds(300)), NOW);
        }

        @Test
        void attemptAtMaxAttemptsMarksDead() {
            when(webhooks.markDead(eq(10L), any(), eq(NOW))).thenReturn(1);
            var claim = ClaimedWebhook.builder().webhookId(10L).nextAttemptNo((short) 6).build();
            var result = WebhookDeliveryResult.builder().errorMessage("Delivery failed before a response was received.")
                    .responseMs(10000).build();

            service.recordAttempt(claim, result);

            verify(webhooks).markDead(10L, "Delivery abandoned after the maximum attempts: Delivery failed before a response was received.", NOW);
            verify(webhooks, never()).markFailedForRetry(any(), any(), any(), any());
        }

        @Test
        void staleCompletionIsDiscardedWithoutError() {
            when(webhooks.markDelivered(10L, NOW)).thenReturn(0);
            var claim = ClaimedWebhook.builder().webhookId(10L).nextAttemptNo((short) 1).build();
            var result = WebhookDeliveryResult.builder().httpStatus((short) 200).responseMs(100).build();

            service.recordAttempt(claim, result);

            verify(attempts).save(any());
            verify(webhooks).markDelivered(10L, NOW);
        }
    }
}
