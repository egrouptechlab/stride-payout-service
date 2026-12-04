package com.stride.payout.messaging.publish;

import com.stride.payout.config.PayoutOutboxSettings;
import com.stride.payout.service.ManualIntervention;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayoutOutboxState {
    private static final Duration MAX_DELAY = Duration.ofHours(1);

    private final PayoutOutboxRepository repository;
    private final Clock clock;
    private final PayoutOutboxSettings settings;

    @Transactional
    public void confirmed(Long id) {
        PayoutOutboxEvent row = repository.findByIdForUpdate(id).orElseThrow();
        if (row.getPublishedAt() != null) return;
        row.setPublishedAt(LocalDateTime.now(clock));
        row.setAttemptCount(row.getAttemptCount() + 1);
        row.setNextAttemptAt(null);
        row.setLastError(null);
    }

    /** Schedules the next try, or gives up and reports the event when no attempts are left. */
    @Transactional
    public void failed(Long id, String reason) {
        PayoutOutboxEvent row = repository.findByIdForUpdate(id).orElseThrow();
        if (row.getPublishedAt() != null) return;
        if (row.getAttemptCount() >= settings.getMaxAttempts()) return;
        int attempts = row.getAttemptCount() + 1;
        row.setAttemptCount(attempts);
        row.setLastError(reason);
        if (attempts < settings.getMaxAttempts()) {
            row.setNextAttemptAt(LocalDateTime.now(clock).plus(delayAfter(attempts)));
            return;
        }
        row.setNextAttemptAt(null);
        if (attempts == settings.getMaxAttempts()) {
            ManualIntervention.reportUndelivered(row.getEventType(), row.getEventId(), row.getBusinessKey());
        }
    }

    private Duration delayAfter(int attempts) {
        Duration delay = settings.getRetryDelay().multipliedBy(1L << Math.min(attempts - 1, 20));
        return delay.compareTo(MAX_DELAY) > 0 ? MAX_DELAY : delay;
    }
}
