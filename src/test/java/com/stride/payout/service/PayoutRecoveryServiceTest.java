package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * Recovery surfaces payouts the worker cannot finish by itself and never resends them: calls left
 * open past the stale cutoff are handed to persistence to be marked UNKNOWN, and API payouts left
 * unsent from before the worker existed are reported to ops at startup.
 */
class PayoutRecoveryServiceTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 25, 12, 0);

    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);
    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);
    private final PayoutDispatchSettings settings = new PayoutDispatchSettings();
    private final PayoutRecoveryService recovery = new PayoutRecoveryService(attempts, persistence,
            Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC), settings);
    private Logger logger;
    private ListAppender<ILoggingEvent> logs;
    private Logger recoveryLogger;
    private ListAppender<ILoggingEvent> recoveryLogs;

    @BeforeEach
    void captureManualInterventionLogs() {
        logger = (Logger) LoggerFactory.getLogger(ManualIntervention.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        recoveryLogger = (Logger) LoggerFactory.getLogger(PayoutRecoveryService.class);
        recoveryLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
        recoveryLogs = new ListAppender<>();
        recoveryLogs.start();
        recoveryLogger.addAppender(recoveryLogs);
    }

    @AfterEach
    void stopCapturing() {
        logger.detachAppender(logs);
        recoveryLogger.detachAppender(recoveryLogs);
    }

    private String recoveryLogMessages() {
        return recoveryLogs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    @Nested
    @DisplayName("The stale-call sweep hands every call still CALLING before now minus staleAfter to persistence, and nothing else")
    class StaleCallSweep {
        @Test
        void everyCallOpenPastTheDefaultTenMinuteCutoffIsMarkedStale() {
            LocalDateTime cutoff = NOW.minusMinutes(10);
            when(attempts.findStaleIds(PayoutAttemptState.CALLING, cutoff)).thenReturn(List.of(7L, 8L));

            recovery.sweepStaleCalls();

            verify(persistence).markStale(7L, cutoff);
            verify(persistence).markStale(8L, cutoff);
        }

        @Test
        void theConfiguredStaleAfterSetsTheCutoff() {
            settings.setStaleAfter(Duration.ofMinutes(30));
            LocalDateTime cutoff = NOW.minusMinutes(30);
            when(attempts.findStaleIds(PayoutAttemptState.CALLING, cutoff)).thenReturn(List.of(9L));

            recovery.sweepStaleCalls();

            verify(persistence).markStale(9L, cutoff);
        }

        @Test
        void aSweepWithNoStaleCallsChangesNothing() {
            recovery.sweepStaleCalls();

            verifyNoInteractions(persistence);
        }

        @Test
        void sweepStaleCallsLogsHowManyStaleAttemptsItFound() {
            LocalDateTime cutoff = NOW.minusMinutes(10);
            when(attempts.findStaleIds(PayoutAttemptState.CALLING, cutoff)).thenReturn(List.of(7L, 8L));

            recovery.sweepStaleCalls();

            assertThat(recoveryLogMessages()).contains("[PayoutDispatch][StaleSweep]", "count=2");
        }
    }

    @Nested
    @DisplayName("At startup each never-sent legacy API payout is reported to ops for manual handling and is not resent")
    class LegacyUnsentPayouts {
        @Test
        void eachLegacyUnsentPayoutIsReportedWithTheSearchableFieldsAndNothingIsSent() {
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setPayoutId(5L);
            attempt.setProviderCode("IM_KE");
            attempt.setProviderCorrelationId("900000000005");
            when(attempts.findLegacyUnsent(PayoutAttemptState.PREPARED)).thenReturn(List.of(attempt));

            recovery.reportLegacyUnsent();

            assertThat(logs.list).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                    .startsWith("[Payout][ManualIntervention]")
                    .contains("never be sent automatically", "Next step:", "payoutId=5", "providerCode=IM_KE",
                            "reference=900000000005", "reason=LEGACY_UNSENT");
            verifyNoInteractions(persistence);
        }

        @Test
        void noLegacyPayoutsMeansNoReport() {
            recovery.reportLegacyUnsent();

            assertThat(logs.list).isEmpty();
        }
    }
}
