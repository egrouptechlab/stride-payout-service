package com.stride.payout.messaging.publish;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.config.PayoutOutboxSettings;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Saves each result event with the caller's transaction, then has it published once that commits.
 * Callers invoke {@link #write} directly, in the same transaction as the business write it
 * reports on, so the two commit or roll back together.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutOutboxWriter {
    private final PayoutOutboxRepository outbox;
    private final PayoutMessagePublisher publisher;
    private final ObjectMapper json;
    private final Clock clock;
    private final PayoutOutboxSettings settings;

    public void write(PayoutMessageEvent event) {
        if (event.getBusinessKey() == null || event.getBusinessKey().isBlank()) {
            throw new IllegalArgumentException("payout outbox event requires a stable business key");
        }
        PayoutOutboxEvent saved = outbox.save(buildOutboxRow(event));
        log.info("[PayoutOutbox][Written] Outbox row saved, publishing after commit. eventType={}, "
                + "eventId={}, businessKey={}",
                saved.getEventType(), saved.getEventId(), saved.getBusinessKey());
        registerAfterCommit(() -> publisher.publish(saved));
    }

    private PayoutOutboxEvent buildOutboxRow(PayoutMessageEvent event) {
        PayoutOutboxEvent row = new PayoutOutboxEvent();
        row.setEventId(UUID.randomUUID().toString());
        row.setEventType(event.getEventType());
        row.setBusinessKey(event.getBusinessKey());
        row.setCreatedAt(LocalDateTime.now(clock));
        // The immediate publish gets this long before the backup run may touch the row.
        row.setNextAttemptAt(row.getCreatedAt().plus(settings.getRetryDelay()));
        try {
            row.setPayload(json.writeValueAsString(event.getPayload()));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("payout event cannot be serialized", error);
        }
        return row;
    }

    /** The row is invisible to other threads until commit, and a rolled-back row must not be sent. */
    private void registerAfterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
