package com.stride.payout.messaging.publish;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.config.PayoutOutboxSettings;
import com.stride.payout.messaging.queues.EventQueueFinder;
import com.stride.payout.messaging.queues.RabbitDestination;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/**
 * An outbox row is marked published only when the broker both routed it to a queue and confirmed it.
 * A message no queue is bound for (a consumer's queue missing, or a misconfigured routing key) would
 * otherwise be confirmed, marked sent and silently dropped, and Finance would never learn the payout's
 * outcome.
 */
@ExtendWith(MockitoExtension.class)
class PayoutMessagePublisherTest {
    private static final long ROW_ID = 7L;

    @Mock
    RabbitTemplate rabbitTemplate;
    @Mock
    EventQueueFinder eventQueueFinder;
    @Mock
    PayoutOutboxRepository outbox;
    @Mock
    PayoutOutboxState state;

    PayoutMessagePublisher publisher;
    PayoutOutboxEvent row;

    @BeforeEach
    void setUp() {
        publisher = new PayoutMessagePublisher(rabbitTemplate, eventQueueFinder, outbox, state, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC), new PayoutOutboxSettings());
        row = new PayoutOutboxEvent();
        row.setId(ROW_ID);
        row.setEventId("0193a0c2-0000-7000-8000-0000000000e1");
        row.setEventType("finance.payout.result.v1");
        row.setBusinessKey("payout:p1");
        row.setPayload("{\"payoutId\":\"p1\",\"status\":\"SUCCESS\"}");
        when(eventQueueFinder.findQueueFor("finance.payout.result.v1")).thenReturn(Optional.of(
                RabbitDestination.builder().exchange("dev.finance").routingKey("finance.payout.result.v1").build()));
    }

    private void brokerAnswers(Consumer<CorrelationData> answer) {
        doAnswer(call -> {
            answer.accept(call.getArgument(3));
            return null;
        }).when(rabbitTemplate).send(eq("dev.finance"), eq("finance.payout.result.v1"), any(Message.class),
                any(CorrelationData.class));
    }

    @Test
    @DisplayName("a routed and confirmed event is marked published")
    void routedAndConfirmed() {
        brokerAnswers(correlation -> correlation.getFuture().complete(new CorrelationData.Confirm(true, null)));

        publisher.publish(row);

        verify(state).confirmed(ROW_ID);
        verify(state, never()).failed(any(), anyString());
    }

    @Test
    @DisplayName("an event no queue is bound for is not marked published, so the outbox retries it")
    void unroutableIsRetried() {
        brokerAnswers(correlation -> {
            correlation.setReturned(new ReturnedMessage(new Message(new byte[0], new MessageProperties()),
                    312, "NO_ROUTE", "dev.finance", "finance.payout.result.v1"));
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
        });

        publisher.publish(row);

        verify(state, never()).confirmed(any());
        verify(state).failed(eq(ROW_ID), eq("unroutable: no queue bound for the routing key"));
    }

    @Test
    @DisplayName("an event the broker refuses is not marked published")
    void nackedIsRetried() {
        brokerAnswers(correlation -> correlation.getFuture().complete(new CorrelationData.Confirm(false, "nack")));

        publisher.publish(row);

        verify(state, never()).confirmed(any());
        verify(state).failed(eq(ROW_ID), anyString());
    }
}
