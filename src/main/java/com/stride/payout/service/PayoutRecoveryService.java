package com.stride.payout.service;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Surfaces payouts the worker cannot finish by itself: calls abandoned by a crash, payouts held
 * after a Finance timeout, and API payouts left unsent from before the worker existed. None of
 * them is resent.
 */
@Service
@RequiredArgsConstructor
public class PayoutRecoveryService {
    private final PayoutAttemptRepository attempts;
    private final PayoutPersistenceService persistence;
    private final Clock clock;
    private final PayoutDispatchSettings settings;

    public void sweepStaleCalls() {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(settings.getStaleAfter());
        attempts.findStaleIds(PayoutAttemptState.CALLING, cutoff)
                .forEach(attemptId -> persistence.markStale(attemptId, cutoff));
    }

    /** Repeats the alert until a person resolves each payout, so one missed log line is not the end. */
    public void remindHeldOnFinanceTimeout() {
        attempts.findHeldOnFinanceTimeout(PayoutAttemptState.PREPARED).forEach(attempt -> ManualIntervention.report(
                attempt.getPayoutId(), attempt.getProviderCode(), attempt.getProviderCorrelationId(),
                "FINANCE_TIMEOUT"));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reportLegacyUnsent() {
        attempts.findLegacyUnsent(PayoutAttemptState.PREPARED).forEach(attempt -> ManualIntervention.report(
                attempt.getPayoutId(), attempt.getProviderCode(), attempt.getProviderCorrelationId(),
                "LEGACY_UNSENT"));
    }
}
