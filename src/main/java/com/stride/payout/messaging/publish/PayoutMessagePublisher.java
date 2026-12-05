package com.stride.payout.messaging.publish;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.stride.payout.config.PayoutOutboxSettings;
import com.stride.payout.messaging.queues.EventQueueFinder;
import com.stride.payout.messaging.queues.RabbitDestination;
import com.stride.shared.util.FailureSummary;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Publishes saved outbox rows to RabbitMQ and marks those the broker routed to a queue and confirmed.
 * Every send is {@code mandatory}, so a row no queue is bound for comes back unroutable and stays
 * queued to retry instead of being confirmed and dropped. Every row goes out
 * in the shared cross-service envelope ({@code {"eventId", "event", "payload": {"data"}}}), the same
 * shape every other app publishing to these queues uses, so a consumer never special-cases which
 * service an event came from.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutMessagePublisher {
    private static final long CONFIRM_TIMEOUT_MS = 5_000L;
    private static final int BATCH_SIZE = 100;
    private static final String EVENT_TYPE_HEADER = "event_type";
    private static final String EVENT_ID_HEADER = "event_id";
    private static final String UNROUTABLE = "unroutable: no queue bound for the routing key";

    private final RabbitTemplate rabbitTemplate;
    private final EventQueueFinder eventQueueFinder;
    private final PayoutOutboxRepository outbox;
    private final PayoutOutboxState state;
    private final ObjectMapper json;
    private final Clock clock;
    private final PayoutOutboxSettings settings;
    private final AtomicBoolean sweeping = new AtomicBoolean();

    /** Publishes one just-saved row without holding up the caller. */
    @Async
    public void publish(PayoutOutboxEvent row) {
        deliver(row);
    }

    /** Retries rows that were not delivered straight away and are due. One run at a time. */
    @Async
    public void publishPending() {
        if (!sweeping.compareAndSet(false, true)) return;
        try {
            outbox.findDue(settings.getMaxAttempts(), LocalDateTime.now(clock), PageRequest.of(0, BATCH_SIZE))
                    .forEach(this::deliver);
        } finally {
            sweeping.set(false);
        }
    }

    private void deliver(PayoutOutboxEvent row) {
        try {
            RabbitDestination destination = eventQueueFinder.findQueueFor(row.getEventType())
                    .orElseThrow(() -> new IllegalStateException("no configured event destination"));
            CorrelationData correlation = send(row, destination);
            if (!isConfirmed(correlation)) {
                state.failed(row.getId(), "broker confirm unavailable");
                log.warn("[PayoutOutbox] RabbitMQ did not confirm the result event; it stays queued and will be "
                        + "retried. eventType={}, eventId={}, businessKey={}",
                        row.getEventType(), row.getEventId(), row.getBusinessKey());
                return;
            }
            // The broker sets any return on the correlation before it confirms.
            if (correlation.getReturned() != null) {
                state.failed(row.getId(), UNROUTABLE);
                log.error("[PayoutOutbox] No queue is bound for the result event; it stays queued and will be "
                        + "retried. Check the consumer's queue and the routing key. eventType={}, eventId={}, "
                        + "businessKey={}, exchange={}, routingKey={}", row.getEventType(), row.getEventId(),
                        row.getBusinessKey(), destination.getExchange(), destination.getRoutingKey());
                return;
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

    /** Sends the row as a mandatory message correlated by its event ID, so its confirm and any return come back on it. */
    private CorrelationData send(PayoutOutboxEvent row, RabbitDestination destination)
            throws JsonProcessingException {
        CorrelationData correlation = new CorrelationData(row.getEventId());
        rabbitTemplate.send(destination.getExchange(), destination.getRoutingKey(), envelopeMessage(row), correlation);
        return correlation;
    }

    private static boolean isConfirmed(CorrelationData correlation) throws Exception {
        try {
            return correlation.getFuture().get(CONFIRM_TIMEOUT_MS, TimeUnit.MILLISECONDS).isAck();
        } catch (TimeoutException noConfirm) {
            return false;
        }
    }

    /**
     * The shared cross-service envelope: {@code eventId} is the stable event ID (same on every retry,
     * so a consumer dedupes on it) and {@code data} is the stored payload unchanged. {@code ref} carries
     * the same value for one more release, for consumers still reading the old name, and is then dropped.
     */
    private Message envelopeMessage(PayoutOutboxEvent row) throws JsonProcessingException {
        ObjectNode envelope = json.createObjectNode();
        envelope.put("eventId", row.getEventId());
        envelope.put("ref", row.getEventId());   // deprecated alias of eventId; remove after one release
        envelope.put("event", row.getEventType());
        envelope.putObject("payload").set("data", json.readTree(row.getPayload()));
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setMessageId(row.getEventId());
        properties.setHeader(EVENT_TYPE_HEADER, row.getEventType());
        properties.setHeader(EVENT_ID_HEADER, row.getEventId());
        return new Message(json.writeValueAsBytes(envelope), properties);
    }
}
