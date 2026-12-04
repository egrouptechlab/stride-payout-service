package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.config.PayoutOutboxSettings;
import com.stride.payout.messaging.queues.EventQueueFinder;
import com.stride.payout.messaging.queues.RabbitDestination;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class PayoutMessagePublisherTest {
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);

    private final EventQueueFinder routes = mock(EventQueueFinder.class);

    private final PayoutOutboxRepository outbox = mock(PayoutOutboxRepository.class);

    private final PayoutOutboxState state = mock(PayoutOutboxState.class);

    private final PayoutMessagePublisher publisher = new PayoutMessagePublisher(
            rabbit, routes, outbox, state, new ObjectMapper(), Clock.systemUTC(), new PayoutOutboxSettings());

    private final PayoutOutboxWriter writer = new PayoutOutboxWriter(
            outbox, publisher, new ObjectMapper(), Clock.systemUTC(), new PayoutOutboxSettings());

    private PayoutOutboxEvent row() {
        PayoutOutboxEvent row = new PayoutOutboxEvent();
        row.setId(7L);
        row.setEventId("stable-event-id");
        row.setEventType("payout.test");
        row.setBusinessKey("payout-42:SUCCESS");
        row.setPayload("{\"amount\":100}");
        return row;
    }

    @Nested
    @DisplayName("An event is written to the transactional outbox with its business key, payload, an event ID and a first retry 30 seconds out")
    class Outbox {
        @Test
        void eventIsSerializedToTheTransactionalOutbox() {
            when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            writer.write(PayoutMessageEvent.builder().eventType("payout.test")
                    .businessKey("payout-42:SUCCESS").payload(Map.of("amount", 100)).build());

            ArgumentCaptor<PayoutOutboxEvent> saved = ArgumentCaptor.forClass(PayoutOutboxEvent.class);
            verify(outbox).save(saved.capture());
            assertThat(saved.getValue().getBusinessKey()).isEqualTo("payout-42:SUCCESS");
            assertThat(saved.getValue().getPayload()).isEqualTo("{\"amount\":100}");
            assertThat(saved.getValue().getEventId()).isNotBlank();
            assertThat(saved.getValue().getNextAttemptAt())
                    .isEqualTo(saved.getValue().getCreatedAt().plusSeconds(30));
        }
    }

    @Nested
    @DisplayName("Publishing a row sends it with its stable event ID and marks it sent on confirmation; a missing route keeps it pending for retry")
    class Delivery {
        @Test
        void confirmedDeliveryWrapsThePayloadInTheSharedRefEventPayloadEnvelope() throws Exception {
            PayoutOutboxEvent row = row();
            when(outbox.findDue(eq(10), any(), any())).thenReturn(List.of(row));
            when(routes.findQueueFor("payout.test")).thenReturn(Optional.of(
                    RabbitDestination.builder().exchange("payout").routingKey("payout.test").build()));
            when(rabbit.invoke(any())).thenAnswer(invocation -> {
                RabbitOperations.OperationsCallback<?> callback = invocation.getArgument(0);
                return callback.doInRabbit(rabbit);
            });
            when(rabbit.waitForConfirms(anyLong())).thenReturn(true);

            publisher.publishPending();

            ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
            verify(rabbit).send(eq("payout"), eq("payout.test"), sent.capture());
            Message message = sent.getValue();
            assertThat(message.getMessageProperties().getHeaders()).containsEntry("event_id", "stable-event-id");
            assertThat(message.getMessageProperties().getHeaders()).containsEntry("event_type", "payout.test");
            JsonNode envelope = new ObjectMapper().readTree(message.getBody());
            assertThat(envelope.get("ref").asText()).isEqualTo("stable-event-id");
            assertThat(envelope.get("event").asText()).isEqualTo("payout.test");
            assertThat(envelope.get("payload").get("data").get("amount").asInt()).isEqualTo(100);
            verify(state).confirmed(7L);
        }

        @Test
        void missingRouteKeepsTheRowPendingForRetry() {
            PayoutOutboxEvent row = row();
            when(outbox.findDue(eq(10), any(), any())).thenReturn(List.of(row));
            when(routes.findQueueFor("payout.test")).thenReturn(Optional.empty());

            publisher.publishPending();

            verify(state).failed(7L, "IllegalStateException");
        }
    }
}
