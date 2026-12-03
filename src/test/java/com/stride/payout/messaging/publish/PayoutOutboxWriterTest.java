package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.config.PayoutOutboxSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PayoutOutboxWriterTest {
    private final PayoutOutboxRepository outbox = mock(PayoutOutboxRepository.class);

    private final PayoutMessagePublisher publisher = mock(PayoutMessagePublisher.class);

    private final PayoutOutboxWriter writer = new PayoutOutboxWriter(outbox, publisher, new ObjectMapper(),
            Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC), new PayoutOutboxSettings());

    private Logger logger;

    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void captureLogs() {
        logger = (Logger) LoggerFactory.getLogger(PayoutOutboxWriter.class);
        logger.setLevel(Level.DEBUG);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @AfterEach
    void stopCapturing() {
        logger.detachAppender(logs);
    }

    private String logMessages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    @Nested
    @DisplayName("A valid event is saved to the outbox and logged, and publishing happens only after commit")
    class Writing {
        @Test
        void writeLogsTheOutboxRowItCreated() {
            var event = PayoutMessageEvent.builder().eventType("finance.payout.result.v1")
                    .businessKey("payout-1:SUCCESS").payload(Map.of()).build();

            writer.write(event);

            assertThat(logMessages()).contains("[PayoutOutbox][Written]", event.getEventType(),
                    event.getBusinessKey());
        }

        @Test
        void publishingIsDeferredWithoutAnActiveTransaction() {
            var event = PayoutMessageEvent.builder().eventType("finance.payout.result.v1")
                    .businessKey("payout-1:SUCCESS").payload(Map.of()).build();
            assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();

            writer.write(event);

            verify(outbox).save(any());
            verifyNoInteractions(publisher);
        }
    }
}
