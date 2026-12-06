package com.stride.payout.service.webhook;

import com.stride.payout.config.WebhookSenderConfig;
import com.stride.shared.util.LogContext;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Claims a bounded batch of due merchant webhooks, then sends them over HTTP after claim
 * transactions commit. Delivery results are persisted separately so slow endpoints hold no row lock.
 */
@Service
@RequiredArgsConstructor
public class MerchantWebhookSenderService {
    private final MerchantWebhookSenderPersistenceService persistence;
    private final MerchantWebhookDeliveryAdapter adapter;
    private final WebhookSenderConfig config;

    /**
     * Claims and delivers up to a configured batch; each row is claimed and committed before its
     * HTTP call.
     *
     * <p>{@code fixedDelay} (not {@code fixedRate}) measures the gap from the end of one run to the
     * start of the next, so a slow batch delays the next tick rather than overlapping it - but only
     * within this one instance. Running several instances is expected; each schedules independently,
     * so {@link MerchantWebhookSenderPersistenceService#claimNext()}'s
     * {@code SELECT TOP (1) ... WITH (UPDLOCK, READPAST, ROWLOCK)} is what actually keeps two instances from delivering
     * the same webhook twice. An exception thrown here is logged and does not cancel future ticks.</p>
     */
    @Scheduled(fixedDelayString = "#{@webhookSenderConfig.fixedDelay.toMillis()}")
    public void send() {
        if (!config.isEnabled()) {
            return;
        }
        for (int sent = 0; sent < config.getBatchSize(); sent++) {
            var next = persistence.claimNext();
            if (next.isEmpty()) {
                return;
            }
            ClaimedWebhook claim = next.get();
            try (var ignored = LogContext.withPayoutId(claim.getPayoutId())) {
                WebhookDeliveryResult result = adapter.deliver(claim);
                persistence.recordAttempt(claim, result);
            }
        }
    }
}
