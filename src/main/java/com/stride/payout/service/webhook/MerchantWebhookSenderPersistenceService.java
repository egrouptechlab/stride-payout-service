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
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Claims due webhook rows and commits before any HTTP call, then records each delivery try in its
 * own transaction. A row already resolved by the time a result returns (e.g. a stale claim after
 * a crash and restart) is left alone rather than overwritten. Every row already has an endpoint
 * (the column is {@code NOT NULL}), so unlike a retained row elsewhere, none is ever held back for
 * a later-active endpoint.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MerchantWebhookSenderPersistenceService {
    private final MerchantWebhookRepository webhooks;
    private final MerchantWebhookEndpointRepository endpoints;
    private final MerchantWebhookAttemptRepository attempts;
    private final WebhookSenderConfig config;
    private final Clock clock;

    /**
     * Claims at most one due row, moving its {@code next_attempt_at} past this attempt's timeout
     * before returning, so a crash mid-delivery doesn't leave it claimable again immediately.
     */
    @Transactional
    public Optional<ClaimedWebhook> claimNext() {
        LocalDateTime now = now();
        List<MerchantWebhook> due = webhooks.findNextDue(now);
        if (due.isEmpty()) {
            return Optional.empty();
        }
        MerchantWebhook webhook = due.getFirst();
        MerchantWebhookEndpoint endpoint = endpoints.findById(webhook.getEndpointId()).orElseThrow();
        webhook.setNextAttemptAt(now.plus(config.getTimeout()).plus(config.getClaimMargin()));
        webhooks.save(webhook);
        int attemptsSoFar = attempts.countByMerchantWebhookId(webhook.getId());
        log.info("[Webhook][Claim] sending merchant webhook: webhookId={}, payoutId={}, payoutBatchId={}, attempt={}",
                webhook.getId(), webhook.getPayoutId(), webhook.getPayoutBatchId(), attemptsSoFar + 1);
        return Optional.of(ClaimedWebhook.builder()
                .webhookId(webhook.getId())
                .idempotencyKey(webhook.getIdempotencyKey())
                .eventType(webhook.getEventType())
                .payload(webhook.getPayload())
                .endpointUrl(endpoint.getUrl())
                .nextAttemptNo((short) (attemptsSoFar + 1))
                .payoutId(webhook.getPayoutId())
                .build());
    }

    /**
     * Records the try, then moves the row to {@code DELIVERED}, back to {@code FAILED} with its
     * next retry time, or to {@code DEAD} at {@code max_attempts} — never a row already resolved.
     */
    @Transactional
    public void recordAttempt(ClaimedWebhook claim, WebhookDeliveryResult result) {
        saveAttempt(claim, result);
        LocalDateTime now = now();
        if (result.isSuccess()) {
            recordDelivered(claim, result, now);
            return;
        }
        if (claim.getNextAttemptNo() >= config.getMaxAttempts()) {
            recordDead(claim, result, now);
            return;
        }
        recordFailedForRetry(claim, result, now);
    }

    private void saveAttempt(ClaimedWebhook claim, WebhookDeliveryResult result) {
        MerchantWebhookAttempt attempt = new MerchantWebhookAttempt();
        attempt.setMerchantWebhookId(claim.getWebhookId());
        attempt.setAttemptNo(claim.getNextAttemptNo());
        attempt.setHttpStatus(result.getHttpStatus());
        attempt.setResponseMs(result.getResponseMs());
        attempt.setErrorMessage(result.getErrorMessage());
        attempts.save(attempt);
    }

    private void recordDelivered(ClaimedWebhook claim, WebhookDeliveryResult result, LocalDateTime now) {
        if (webhooks.markDelivered(claim.getWebhookId(), now) == 0) {
            log.info("[Webhook][Stale] delivered result ignored, webhook already resolved: webhookId={}",
                    claim.getWebhookId());
            return;
        }
        log.info("[Webhook][Delivered] merchant webhook delivered: webhookId={}, attempt={}, httpStatus={}",
                claim.getWebhookId(), claim.getNextAttemptNo(), result.getHttpStatus());
    }

    private void recordDead(ClaimedWebhook claim, WebhookDeliveryResult result, LocalDateTime now) {
        String description = MerchantWebhookStatus.DEAD.describe(describeFailure(result));
        if (webhooks.markDead(claim.getWebhookId(), description, now) == 0) {
            log.info("[Webhook][Stale] dead result ignored, webhook already resolved: webhookId={}",
                    claim.getWebhookId());
            return;
        }
        log.error("[Webhook][Dead] merchant webhook abandoned after max attempts: webhookId={}, attempts={}, httpStatus={}",
                claim.getWebhookId(), claim.getNextAttemptNo(), result.getHttpStatus());
    }

    private void recordFailedForRetry(ClaimedWebhook claim, WebhookDeliveryResult result, LocalDateTime now) {
        String description = MerchantWebhookStatus.FAILED.describe(describeFailure(result));
        LocalDateTime nextAttemptAt = now.plus(retryDelay(claim.getNextAttemptNo()));
        if (webhooks.markFailedForRetry(claim.getWebhookId(), description, nextAttemptAt, now) == 0) {
            log.info("[Webhook][Stale] failure result ignored, webhook already resolved: webhookId={}",
                    claim.getWebhookId());
            return;
        }
        log.warn("[Webhook][Retry] merchant webhook failed, retry scheduled: webhookId={}, attempt={}, httpStatus={}, nextAttemptAt={}",
                claim.getWebhookId(), claim.getNextAttemptNo(), result.getHttpStatus(), nextAttemptAt);
    }

    /** Beyond the configured schedule's length, every further attempt reuses its last delay. */
    private Duration retryDelay(short justAttemptedNo) {
        List<Duration> schedule = config.getRetrySchedule();
        int index = Math.min(justAttemptedNo - 1, schedule.size() - 1);
        return schedule.get(index);
    }

    private String describeFailure(WebhookDeliveryResult result) {
        return result.getHttpStatus() != null
                ? "HTTP " + result.getHttpStatus() + (result.getErrorMessage() == null ? "" : ": " + result.getErrorMessage())
                : result.getErrorMessage();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }
}
