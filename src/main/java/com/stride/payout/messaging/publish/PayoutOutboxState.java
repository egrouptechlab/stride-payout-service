package com.stride.payout.messaging.publish;

import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayoutOutboxState {
    private final PayoutOutboxRepository repository;
    private final Clock clock;

    @Transactional
    public void confirmed(Long id) {
        PayoutOutboxEvent row = repository.findById(id).orElseThrow();
        row.setPublishedAt(LocalDateTime.now(clock));
        row.setAttemptCount(row.getAttemptCount() + 1);
        row.setLastError(null);
    }

    @Transactional
    public void failed(Long id, String reason) {
        PayoutOutboxEvent row = repository.findById(id).orElseThrow();
        row.setAttemptCount(row.getAttemptCount() + 1);
        row.setLastError(reason);
    }
}
