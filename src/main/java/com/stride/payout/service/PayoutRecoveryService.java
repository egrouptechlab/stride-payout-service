package com.stride.payout.service;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Surfaces payouts the worker cannot finish by itself: calls abandoned by a crash, and API payouts
 * left unsent from before the worker existed. Neither is resent.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutRecoveryService {
    private final PayoutAttemptRepository attempts;
    private final PayoutPersistenceService persistence;
    private final Clock clock;
    private final PayoutDispatchSettings settings;

    public void sweepStaleCalls() {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(settings.getStaleAfter());
        List<Long> staleIds = attempts.findStaleIds(PayoutAttemptState.CALLING, cutoff);
        if (!staleIds.isEmpty()) {
            log.info("[PayoutDispatch][StaleSweep] Found calls abandoned before the cutoff; each is "
                    + "reported separately as it is marked. count={}, cutoff={}",
                    staleIds.size(), cutoff);
        }
        staleIds.forEach(attemptId -> persistence.markStale(attemptId, cutoff));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reportLegacyUnsent() {
        attempts.findLegacyUnsent(PayoutAttemptState.PREPARED).forEach(attempt -> ManualIntervention.report(
                attempt.getPayoutId(), attempt.getProviderCode(), attempt.getProviderCorrelationId(),
                "LEGACY_UNSENT"));
    }
}
