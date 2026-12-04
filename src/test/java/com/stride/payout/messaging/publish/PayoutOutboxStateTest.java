package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.stride.payout.config.PayoutOutboxSettings;
import com.stride.payout.service.ManualIntervention;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.jpa.repository.Lock;

class PayoutOutboxStateTest {
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-11-25T12:00:00");

    private final PayoutOutboxRepository repository = mock(PayoutOutboxRepository.class);

    private final PayoutOutboxState state = new PayoutOutboxState(repository,
            Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC), new PayoutOutboxSettings());

    private PayoutOutboxEvent row(int attempts) {
        PayoutOutboxEvent row = new PayoutOutboxEvent();
        row.setId(7L);
        row.setEventId("event-7");
        row.setEventType("finance.payout.result.v1");
        row.setBusinessKey("payout-7:SUCCESS");
        row.setAttemptCount(attempts);
        when(repository.findByIdForUpdate(7L)).thenReturn(Optional.of(row));
        return row;
    }

    @Test
    void stateUpdatesReadTheOutboxRowUnderAWriteLock() throws NoSuchMethodException {
        Lock lock = PayoutOutboxRepository.class.getMethod("findByIdForUpdate", Long.class)
                .getAnnotation(Lock.class);
        assertThat(lock).isNotNull();
        assertThat(lock.value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
    }

    @Nested
    @DisplayName("Each failed delivery doubles the wait from 30 seconds up to an hour, and the tenth failure stops retrying and alerts ops once")
    class Retries {
        @ParameterizedTest
        @CsvSource({"0, 30", "1, 60", "2, 120", "6, 1920", "7, 3600", "8, 3600"})
        void eachFailureWaitsLongerThanTheLastUpToAnHour(int earlierFailures, long delaySeconds) {
            PayoutOutboxEvent row = row(earlierFailures);

            state.failed(7L, "broker down");

            assertThat(row.getAttemptCount()).isEqualTo(earlierFailures + 1);
            assertThat(row.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(delaySeconds));
            assertThat(row.getLastError()).isEqualTo("broker down");
        }

        @Test
        void theTenthFailureStopsRetryingAndAlertsOnce() {
            PayoutOutboxEvent row = row(9);

            try (var intervention = mockStatic(ManualIntervention.class)) {
                state.failed(7L, "broker down");
                state.failed(7L, "broker down");
                intervention.verify(() -> ManualIntervention.reportUndelivered(
                        "finance.payout.result.v1", "event-7", "payout-7:SUCCESS"));
            }

            assertThat(row.getNextAttemptAt()).isNull();
        }
    }

    @Nested
    @DisplayName("A failure reported after a row was delivered leaves the row untouched")
    class DeliveredRows {
        @Test
        void aLateFailureDoesNotTouchADeliveredRow() {
            PayoutOutboxEvent row = row(1);
            row.setPublishedAt(NOW);

            state.failed(7L, "late");

            assertThat(row.getAttemptCount()).isEqualTo(1);
            assertThat(row.getLastError()).isNull();
        }

        @Test
        void aRepeatedConfirmationDoesNotChangeTheDeliveredRow() {
            PayoutOutboxEvent row = row(1);
            row.setPublishedAt(NOW.minusMinutes(1));

            state.confirmed(7L);

            assertThat(row.getAttemptCount()).isEqualTo(1);
            assertThat(row.getPublishedAt()).isEqualTo(NOW.minusMinutes(1));
        }
    }
}
