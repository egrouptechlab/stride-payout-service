package com.stride.payout.service;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.PayoutLifecycle;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides what happens to a worker payout that was provably not sent: a disabled provider holds
 * it, anything else fails it immediately as NOT_SENT. The caller is responsible for any retrying
 * before this is reached.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutDeferralService {
    private static final String NOT_SENT = "NOT_SENT";
    private static final Duration DISABLED_DELAY = Duration.ofSeconds(60);

    private final PayoutAttemptRepository attempts;
    private final PayoutRepository payouts;
    private final PayoutOutcomePublisher outcomes;
    private final Clock clock;
    private final PayoutDispatchSettings settings;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void defer(Long attemptId, RuntimeException cause) {
        PayoutAttempt attempt = attempts.findByIdForUpdate(attemptId).orElseThrow();
        if (attempt.getState() != PayoutAttemptState.CALLING) return;
        attempt.setState(PayoutAttemptState.PREPARED);
        attempt.setStartedAt(null);
        if (cause instanceof ProviderDisabledException) {
            holdForDisabledProvider(attempt);
        } else {
            fail(attempt, LocalDateTime.now(clock));
        }
    }

    private void holdForDisabledProvider(PayoutAttempt attempt) {
        if (attempt.getFirstFailedAt() != null) {
            attempt.setFirstFailedAt(null);
            attempt.setTryCount(0);
        }
        attempt.setTryCount(attempt.getTryCount() + 1);
        attempt.setNextAttemptAt(LocalDateTime.now(clock).plus(DISABLED_DELAY));
        long reportAt = Math.max(1, settings.getRetryWindow().dividedBy(DISABLED_DELAY));
        if (attempt.getTryCount() == reportAt) {
            report(attempt, "PROVIDER_DISABLED");
        }
    }

    private void fail(PayoutAttempt attempt, LocalDateTime now) {
        Payout payout = payouts.findByIdForUpdate(attempt.getPayoutId()).orElseThrow();
        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.REJECTED);
        attempt.setResponseCode(NOT_SENT);
        attempt.setRespondedAt(now);
        payout.setResultCode(NOT_SENT);
        payout.setResultDescription("The payout could not be sent");
        payout.setCompletedAt(now);
        outcomes.publishFinalResult(payout);
        report(attempt, NOT_SENT);
    }

    private void report(PayoutAttempt attempt, String reason) {
        ManualIntervention.report(attempt.getPayoutId(), attempt.getProviderCode(),
                attempt.getProviderCorrelationId(), reason);
    }
}
