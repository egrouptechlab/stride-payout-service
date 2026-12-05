package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class PayoutDispatchWorkerTest {
    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);
    private final BankRepository banks = mock(BankRepository.class);
    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);
    private final PayoutSender sender = mock(PayoutSender.class);
    private final PayoutDeferralService deferral = mock(PayoutDeferralService.class);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private PayoutDispatchWorker worker() {
        PayoutProvider provider = mock(PayoutProvider.class);
        when(provider.providerCode()).thenReturn("SAF_KE");
        PayoutDispatchSettings settings = new PayoutDispatchSettings();
        PayoutDispatchWorker worker = new PayoutDispatchWorker(attempts, payouts, accounts, banks,
                new PayoutProviderRegistry(List.of(provider)), persistence, sender, deferral,
                Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC),
                settings, new Semaphore(settings.getMaxInFlight()), executor);
        return spy(worker);
    }

    private void prepareAttempt() {
        when(persistence.claimDue(7L)).thenReturn(true);
        PayoutAttempt attempt = new PayoutAttempt();
        attempt.setId(7L);
        attempt.setPayoutId(5L);
        attempt.setSourceAccountId(3L);
        attempt.setProviderCode("SAF_KE");
        when(attempts.findById(7L)).thenReturn(Optional.of(attempt));
        Payout payout = new Payout();
        payout.setId(5L);
        payout.setAmount(new java.math.BigDecimal("100.00"));
        when(payouts.findById(5L)).thenReturn(Optional.of(payout));
    }

    @Test
    void aMissingRowRaceIsRetriedAndSucceedsOnTheThirdAttempt() {
        prepareAttempt();
        PayoutAccount account = new PayoutAccount();
        account.setIdentifier("600000");
        when(accounts.findById(3L)).thenReturn(Optional.empty(), Optional.empty(), Optional.of(account));
        PayoutDispatchWorker worker = worker();
        doNothing().when(worker).waitBeforeRetry(any());

        worker.claimAndDispatchAttempt(7L);

        verify(worker, times(2)).waitBeforeRetry(any());
        verify(sender, times(1)).send(any(), any(), any(), eq(3L));
        verifyNoInteractions(deferral);
    }

    @Test
    void exhaustingAllAttemptsFailsThroughDeferral() {
        prepareAttempt();
        when(accounts.findById(3L)).thenReturn(Optional.empty());
        PayoutDispatchWorker worker = worker();
        doNothing().when(worker).waitBeforeRetry(any());

        worker.claimAndDispatchAttempt(7L);

        verify(worker, times(2)).waitBeforeRetry(any());
        verify(deferral, times(1)).defer(eq(7L), any(NoSuchElementException.class));
        verifyNoInteractions(sender);
    }

    @Test
    void aDisabledProviderBypassesRetryAndDefersImmediately() {
        prepareAttempt();
        PayoutAccount account = new PayoutAccount();
        account.setIdentifier("600000");
        when(accounts.findById(3L)).thenReturn(Optional.of(account));
        ProviderDisabledException cause = new ProviderDisabledException("SAF_KE");
        doThrow(new PayoutNotSentException(cause)).when(sender).send(any(), any(), any(), any());
        PayoutDispatchWorker worker = worker();
        doNothing().when(worker).waitBeforeRetry(any());

        worker.claimAndDispatchAttempt(7L);

        verify(worker, never()).waitBeforeRetry(any());
        verify(deferral, times(1)).defer(7L, cause);
    }

    @Test
    void anUnexpectedFailureAfterProviderContactIsNeverRetriedOrDeferred() {
        prepareAttempt();
        PayoutAccount account = new PayoutAccount();
        account.setIdentifier("600000");
        when(accounts.findById(3L)).thenReturn(Optional.of(account));
        doThrow(new IllegalStateException("ambiguous")).when(sender).send(any(), any(), any(), any());
        PayoutDispatchWorker worker = worker();
        doNothing().when(worker).waitBeforeRetry(any());

        worker.claimAndDispatchAttempt(7L);

        verify(worker, never()).waitBeforeRetry(any());
        verifyNoInteractions(deferral);
        verify(sender, times(1)).send(any(), any(), any(), any());
    }

    @Test
    void anInterruptedSleepStopsRetryingAndFailsThroughDeferralInsteadOfRetryingWhileInterrupted() {
        prepareAttempt();
        when(accounts.findById(3L)).thenReturn(Optional.empty());
        PayoutDispatchWorker worker = worker();
        doAnswer(invocation -> {
            Thread.currentThread().interrupt();
            return null;
        }).when(worker).waitBeforeRetry(any());

        try {
            worker.claimAndDispatchAttempt(7L);

            verify(worker, times(1)).waitBeforeRetry(any());
            verify(accounts, times(1)).findById(3L);
            verify(deferral, times(1)).defer(eq(7L), any(NoSuchElementException.class));
        } finally {
            Thread.interrupted(); // clear the flag so it doesn't leak into later tests
        }
    }

    @Test
    void resolvesTheProviderOnlyOnceEvenThoughItsNeededForBothTheClaimAndTheSend() {
        prepareAttempt();
        PayoutAccount account = new PayoutAccount();
        account.setIdentifier("600000");
        when(accounts.findById(3L)).thenReturn(Optional.of(account));
        PayoutProvider provider = mock(PayoutProvider.class);
        when(provider.providerCode()).thenReturn("SAF_KE");
        PayoutProviderRegistry registry = spy(new PayoutProviderRegistry(List.of(provider)));
        PayoutDispatchSettings settings = new PayoutDispatchSettings();
        PayoutDispatchWorker worker = spy(new PayoutDispatchWorker(attempts, payouts, accounts, banks,
                registry, persistence, sender, deferral,
                Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC),
                settings, new Semaphore(settings.getMaxInFlight()), executor));
        doNothing().when(worker).waitBeforeRetry(any());

        worker.claimAndDispatchAttempt(7L);

        verify(registry, times(1)).require("SAF_KE");
        verify(sender, times(1)).send(eq(provider), any(), any(), eq(3L));
    }

    @Test
    void waitBeforeRetryReturnsPromptlyAndRestoresInterruption() {
        PayoutDispatchWorker worker = worker();
        Thread.currentThread().interrupt();
        try {
            worker.waitBeforeRetry(Duration.ofMillis(50));
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted(); // clear the flag so it doesn't leak into later tests
        }
    }

    @Test
    void aLostClaimRaceIsLoggedInsteadOfSilentlyDoingNothing() {
        when(persistence.claimDue(7L)).thenReturn(false);
        PayoutDispatchWorker worker = worker();

        List<ILoggingEvent> events = capturingLogs(() -> worker.claimAndDispatchAttempt(7L));

        assertThat(events).filteredOn(event -> event.getFormattedMessage().startsWith("[PayoutDispatch][ClaimMiss]"))
                .singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("attemptId=7");
        verifyNoInteractions(sender, deferral);
    }

    @Test
    void dispatchDueAttemptsLogsHowManyAttemptsItFoundAndStarted() {
        when(attempts.findDueIds(eq(PayoutAttemptState.PREPARED), any(), any())).thenReturn(List.of(7L, 8L));
        PayoutDispatchWorker worker = worker();

        List<ILoggingEvent> events = capturingLogs(worker::dispatchDueAttempts);

        assertThat(events).filteredOn(event -> event.getFormattedMessage().startsWith("[PayoutDispatch][DispatchDue]"))
                .singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("due=2", "started=2");
    }

    @Test
    void dispatchDueAttemptsLogsWhenNoPermitIsAvailable() {
        PayoutProvider provider = mock(PayoutProvider.class);
        when(provider.providerCode()).thenReturn("SAF_KE");
        PayoutDispatchSettings settings = new PayoutDispatchSettings();
        PayoutDispatchWorker worker = new PayoutDispatchWorker(attempts, payouts, accounts, banks,
                new PayoutProviderRegistry(List.of(provider)), persistence, sender, deferral,
                Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC),
                settings, new Semaphore(0), executor);

        List<ILoggingEvent> events = capturingLogs(worker::dispatchDueAttempts);

        assertThat(events).filteredOn(event -> event.getFormattedMessage().startsWith("[PayoutDispatch][Saturated]"))
                .hasSize(1);
        verifyNoInteractions(attempts);
    }

    @Test
    void aDispatchAttemptAfterShutdownIsLoggedInsteadOfSilentlyDroppingThePermit() {
        executor.shutdown();
        PayoutDispatchWorker worker = worker();

        List<ILoggingEvent> events = capturingLogs(() -> worker.dispatchNow(7L));

        assertThat(events)
                .filteredOn(event -> event.getFormattedMessage().startsWith("[PayoutDispatch][ShuttingDown]"))
                .singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("attemptId=7");
    }

    private List<ILoggingEvent> capturingLogs(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(PayoutDispatchWorker.class);
        ch.qos.logback.classic.Level originalLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.setLevel(ch.qos.logback.classic.Level.DEBUG); // DEBUG-level lines need this; WARN/INFO pass through either way
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
        }
        return appender.list;
    }
}
