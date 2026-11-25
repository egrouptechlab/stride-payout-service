package com.stride.payout.messaging.publish;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.messaging.queues.EventQueueFinder;
import com.stride.payout.messaging.queues.RabbitDestination;
import com.stride.shared.util.FailureSummary;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Stores events with the payout transaction, then relays confirmed messages from durable rows. */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutMessagePublisher {
    private static final long CONFIRM_TIMEOUT_MS = 5_000L;
    private static final String EVENT_TYPE_HEADER = "event_type";
    private static final String EVENT_ID_HEADER = "event_id";

    private final RabbitTemplate rabbitTemplate;
    private final EventQueueFinder eventQueueFinder;
    private final PayoutOutboxRepository outbox;
    private final PayoutOutboxState state;
    private final ObjectMapper json;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onPayoutMessage(PayoutMessageEvent event) {
        if (event.getBusinessKey() == null || event.getBusinessKey().isBlank()) {
            throw new IllegalArgumentException("payout outbox event requires a stable business key");
        }
        PayoutOutboxEvent row = new PayoutOutboxEvent();
        row.setEventId(UUID.randomUUID().toString());
        row.setEventType(event.getEventType());
        row.setBusinessKey(event.getBusinessKey());
        row.setCreatedAt(LocalDateTime.now(clock));
        try {
            row.setPayload(json.writeValueAsString(event.getPayload()));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("payout event cannot be serialized", error);
        }
        outbox.save(row);
    }

    public void publishPending() {
        for (PayoutOutboxEvent row : outbox.findTop100ByPublishedAtIsNullOrderByIdAsc()) {
            try {
                RabbitDestination destination = eventQueueFinder.findQueueFor(row.getEventType())
                        .orElseThrow(() -> new IllegalStateException("no configured event destination"));
                if (!sendAndAwaitConfirmation(row, destination)) {
                    state.failed(row.getId(), "broker confirm unavailable");
                    log.warn("[PayoutOutbox] RabbitMQ did not confirm the result event; it stays queued and will be "
                            + "retried. eventType={}, eventId={}, businessKey={}",
                            row.getEventType(), row.getEventId(), row.getBusinessKey());
                    continue;
                }
                state.confirmed(row.getId());
                log.info("[PayoutOutbox] Result event delivered. eventType={}, eventId={}, businessKey={}",
                        row.getEventType(), row.getEventId(), row.getBusinessKey());
            } catch (Exception error) {
                state.failed(row.getId(), error.getClass().getSimpleName());
                log.error("[PayoutOutbox] Result event could not be published; consumers have not been told yet. It "
                        + "will be retried; check the broker and event destinations. eventType={}, eventId={}, "
                        + "businessKey={}, failure={}",
                        row.getEventType(), row.getEventId(), row.getBusinessKey(),
                        FailureSummary.of(error));
            }
        }
    }

    private boolean sendAndAwaitConfirmation(PayoutOutboxEvent row, RabbitDestination destination)
            throws JsonProcessingException {
        Object payload = deserialize(row);
        return Boolean.TRUE.equals(rabbitTemplate.invoke(operations -> {
            operations.convertAndSend(destination.getExchange(), destination.getRoutingKey(), payload,
                    message -> addHeaders(message, row));
            return operations.waitForConfirms(CONFIRM_TIMEOUT_MS);
        }));
    }

    private Object deserialize(PayoutOutboxEvent row) throws JsonProcessingException {
        return switch (row.getEventType()) {
            case PayoutOutcomePublisher.FINANCE_EVENT -> json.readValue(row.getPayload(), FinancePayoutResult.class);
            case PayoutOutcomePublisher.NOTIFICATION_EVENT -> json.readValue(row.getPayload(), NotificationPayoutResult.class);
            case PayoutOutcomePublisher.COLLECTION_EVENT -> json.readValue(row.getPayload(), CollectionPayoutResult.class);
            default -> json.readTree(row.getPayload());
        };
    }

    private Message addHeaders(Message message, PayoutOutboxEvent row) {
        message.getMessageProperties().setHeader(EVENT_TYPE_HEADER, row.getEventType());
        message.getMessageProperties().setHeader(EVENT_ID_HEADER, row.getEventId());
        return message;
    }
}
