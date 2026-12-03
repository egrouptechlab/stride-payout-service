package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.shared.util.LogContext;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.domain.PageRequest;

class PayoutDispatchWorkerTest {
    private final Logger logger = (Logger) LoggerFactory.getLogger(PayoutDispatchWorker.class);

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logger.setLevel(Level.DEBUG);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
        logger.detachAppender(logs);
        logs.stop();
    }

    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);

    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);

    private final PayoutProvider provider = mock(PayoutProvider.class);

    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);

    private final PayoutSender sender = mock(PayoutSender.class);

    private final PayoutDeferralService deferral = mock(PayoutDeferralService.class);

    private final HeldExecutor executor = new HeldExecutor();

    private PayoutDispatchWorker worker(int limit) {
        var settings = new PayoutDispatchSettings();
        settings.setMaxInFlight(limit);
        when(provider.code()).thenReturn("SAF_KE");
        return new PayoutDispatchWorker(attempts, payouts, accounts, mock(BankRepository.class),
                new PayoutProviderRegistry(List.of(provider)), persistence, sender, deferral,
                Clock.systemUTC(), settings, executor);
    }

    private void stored() {
        var attempt = new PayoutAttempt();
        attempt.setId(7L);
        attempt.setPayoutId(5L);
        attempt.setProviderCode("SAF_KE");
        attempt.setSourceAccountId(3L);
        var payout = new Payout();
        payout.setId(5L);
        payout.setMerchantTransactionReference("origin-1");
        payout.setDestinationAccount("+254712345678");
        payout.setDestinationType("MOBILE_MONEY");
        payout.setAmount(new BigDecimal("100.00"));
        payout.setCustomerCharges(new BigDecimal("5.00"));
        payout.setCurrency("KES");
        payout.setPaymentPurpose("BUSINESS");
        payout.setDescription("invoice-1");
        var account = new PayoutAccount();
        account.setIdentifier("600000");
        when(attempts.findById(7L)).thenReturn(Optional.of(attempt));
        when(payouts.findById(5L)).thenReturn(Optional.of(payout));
        when(accounts.findById(3L)).thenReturn(Optional.of(account));
    }

    /** Keeps submitted tasks unrun, so in-flight permits stay taken. */
    private static final class HeldExecutor extends AbstractExecutorService {
        private final List<Runnable> tasks = new ArrayList<>();
        @Override public void execute(Runnable task) { tasks.add(task); }
        @Override public void shutdown() {}
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    @Nested
    @DisplayName("A claimed payout is rebuilt from stored data and sent; a lost claim sends nothing")
    class Sending {
        @Test
        void sendsAClaimedPayoutRebuiltFromStoredData() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            worker(20).send(7L);
            var command = ArgumentCaptor.forClass(PayoutProviderRequest.class);
            verify(sender).send(eq(provider), any(), command.capture(), eq(3L));
            assertThat(command.getValue().getAmount()).isEqualByComparingTo("95.00");
            assertThat(command.getValue().getRecipientIdentifier()).isEqualTo("+254712345678");
            assertThat(command.getValue().getReference()).isEqualTo("invoice-1");
            assertThat(command.getValue().getSourceIdentifier()).isEqualTo("600000");
        }

        @Test
        void aLostClaimSendsNothing() {
            worker(20).send(7L);
            verifyNoInteractions(sender, deferral);
        }

        @Test
        void submitSetsPayoutIdInMdcForTheDurationOfTheSend() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            var capturedPayoutIdDuringSend = new AtomicReference<String>();
            org.mockito.Mockito.doAnswer(invocation -> {
                capturedPayoutIdDuringSend.set(MDC.get(LogContext.PAYOUT_ID));
                return null;
            }).when(sender).send(any(), any(), any(), any());

            worker(20).send(7L);

            assertThat(capturedPayoutIdDuringSend.get()).isEqualTo("5");
        }
    }

    @Nested
    @DisplayName("A failure before sending defers the payout with its cause, and an error after sending is never deferred")
    class Failures {
        @Test
        void anUnsentPayoutIsDeferredWithItsCause() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            var cause = new IllegalStateException("finance down");
            doThrow(new PayoutNotSentException(cause)).when(sender).send(any(), any(), any(), any());
            worker(20).send(7L);
            verify(deferral).defer(7L, cause);
        }

        @Test
        void anErrorAfterSendingIsNeverDeferred() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            doThrow(new IllegalStateException("db down")).when(sender).send(any(), any(), any(), any());
            worker(20).send(7L);
            verify(deferral, never()).defer(any(), any());
        }

        @Test
        void thePayoutIdIsStillInMdcWhenAnErrorAfterSendingIsLogged() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            doThrow(new IllegalStateException("db down")).when(sender).send(any(), any(), any(), any());

            worker(20).send(7L);

            assertThat(logs.list).filteredOn(event -> event.getFormattedMessage().contains("[PayoutDispatch][Error]"))
                    .extracting(event -> event.getMDCPropertyMap().get(LogContext.PAYOUT_ID))
                    .containsExactly("5");
            assertThat(MDC.get(LogContext.PAYOUT_ID)).isNull();
        }

        @Test
        void thePayoutIdIsStillInMdcWhenTheDeferralIsRecorded() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            var cause = new IllegalStateException("finance down");
            doThrow(new PayoutNotSentException(cause)).when(sender).send(any(), any(), any(), any());
            var capturedPayoutIdDuringDefer = new AtomicReference<String>();
            org.mockito.Mockito.doAnswer(invocation -> {
                capturedPayoutIdDuringDefer.set(MDC.get(LogContext.PAYOUT_ID));
                return null;
            }).when(deferral).defer(any(), any());

            worker(20).send(7L);

            assertThat(capturedPayoutIdDuringDefer.get()).isEqualTo("5");
            assertThat(MDC.get(LogContext.PAYOUT_ID)).isNull();
        }
    }

    @Nested
    @DisplayName("The worker sends no more than its in-flight limit, starts a new payout at once or as soon as a slot frees, starts nothing while stopping, and refuses a limit below one")
    class Capacity {
        @Test
        void takesNoMorePayoutsThanItsLimit() {
            when(attempts.findDueIds(any(), any(), eq(PageRequest.of(0, 2)))).thenReturn(List.of(1L, 2L));
            var worker = worker(2);
            worker.poll();
            worker.poll();
            assertThat(executor.tasks).hasSize(2);
        }

        @Test
        void aNewPayoutIsSentStraightAwayWithoutWaitingForAPoll() {
            stored();
            when(persistence.claimDue(7L)).thenReturn(true);
            worker(20).dispatchNow(7L);
            verifyNoInteractions(sender);
            executor.tasks.getFirst().run();
            verify(sender).send(eq(provider), any(), any(), eq(3L));
        }

        @Test
        void aNewPayoutBeyondTheLimitIsPickedUpAsSoonAsASendFinishes() {
            when(attempts.findDueIds(any(), any(), eq(PageRequest.of(0, 1)))).thenReturn(List.of(2L));
            var worker = worker(1);
            worker.dispatchNow(1L);
            worker.dispatchNow(2L);
            assertThat(executor.tasks).hasSize(1);

            executor.tasks.getFirst().run();

            assertThat(executor.tasks).hasSize(2);
        }

        @Test
        void aStoppingWorkerStartsNothingNew() {
            var worker = worker(20);
            worker.stop();
            worker.dispatchNow(7L);
            assertThat(executor.tasks).isEmpty();
        }

        @Test
        void aLimitBelowOneIsRejectedInsteadOfSilentlySendingNothing() {
            assertThatThrownBy(() -> new PayoutDispatchSettings().setMaxInFlight(0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
