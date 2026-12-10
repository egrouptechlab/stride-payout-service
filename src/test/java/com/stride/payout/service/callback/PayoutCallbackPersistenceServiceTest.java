package com.stride.payout.service.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.shared.util.LogContext;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class PayoutCallbackPersistenceServiceTest {
    private final Logger logger = (Logger) LoggerFactory.getLogger(PayoutCallbackPersistenceService.class);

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

    private String logMessages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private ProviderPayoutCallback callback(String type, String code, String receipt) {
        return callback(type, code, receipt, null);
    }

    private ProviderPayoutCallback callback(String type, String code, String receipt, String amount) {
        ProviderPayoutCallback callback = new ProviderPayoutCallback();
        callback.setMessageType(type);
        callback.setResultCode(code);
        callback.setProviderTransactionId(receipt);
        callback.setDecision("UNMATCHED");
        callback.setPayload(amount == null ? "{}" : "{\"amount\":" + amount + "}");
        return callback;
    }

    @Nested
    @DisplayName("A historical timeout is ignored and the later result settles; a success whose amount does not match leaves the payout UNKNOWN and quarantines later callbacks")
    class Outcomes {
        @Test
        void historicalTimeoutIsIgnoredAndLaterResultSettles() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setCustomerCharges(new BigDecimal("5.00"));
            payout.setStatus(PayoutStatus.SUBMITTED);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.ACCEPTED);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            ProviderPayoutCallback timeout = callback("TIMEOUT", null, null);
            ProviderPayoutCallback result = callback("RESULT", "0", "R1", "95.00");
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of(timeout)).thenReturn(List.of(result));

            service.applyUnmatched(42L, 3L, "C1");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
            assertThat(timeout.getDecision()).isEqualTo("IGNORED");

            service.applyUnmatched(42L, 3L, "C1");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);
            assertThat(payout.getProviderTransactionId()).isEqualTo("R1");
            assertThat(result.getDecision()).isEqualTo("APPLIED");
        }

        @Test
        void applyUnmatchedSetsPayoutIdInMdcOnceTheCorrelationIdMatchesAnAttempt() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setCustomerCharges(new BigDecimal("5.00"));
            payout.setStatus(PayoutStatus.SUBMITTED);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.ACCEPTED);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            ProviderPayoutCallback result = callback("RESULT", "0", "R1", "95.00");
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of(result));

            service.applyUnmatched(42L, 3L, "C1");

            assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("5");
        }

        @Test
        void applyUnmatchedLogsThePayoutIdAlongsideTheCorrelationIdSoAnAsyncCallbackCanStillBeJoinedByHand() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            Payout payout = new Payout();
            payout.setId(5L);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.ACCEPTED);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of());

            service.applyUnmatched(42L, 3L, "C1");

            assertThat(logMessages()).contains("[PayoutCallback][Matched]", "payoutId=5", "reference=C1");
        }

        @Test
        void linksTheInboundRowToThePayoutOnceItMatches() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            Payout payout = new Payout();
            payout.setId(5L);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.ACCEPTED);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of());

            service.applyUnmatched(42L, 3L, "C1");

            verify(recorder).linkToPayout(42L, payout.getId());
        }

        @Test
        void leavesTheInboundRowUnlinkedWhenNothingMatchesYet() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "unknown-correlation"))
                    .thenReturn(Optional.empty());

            service.applyUnmatched(42L, 3L, "unknown-correlation");

            verifyNoInteractions(recorder);
        }

        @Test
        void leavesMismatchedSuccessUnknownForManualReconciliation() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setCustomerCharges(new BigDecimal("5.00"));
            payout.setStatus(PayoutStatus.SUBMITTED);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.ACCEPTED);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            ProviderPayoutCallback mismatched = callback("RESULT", "0", "R1", "94.00");
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of(mismatched));

            service.applyUnmatched(42L, 3L, "C1");

            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
            assertThat(mismatched.getDecision()).isEqualTo("APPLIED");
            assertThat(mismatched.getReasonCode()).isEqualTo("AMOUNT_MISMATCH");
            assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.UNKNOWN);
            verify(outcomes).publishFinalResult(payout);
        }

        @Test
        void quarantinesConflictingCallbacksAfterAnAmountMismatch() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setStatus(PayoutStatus.SUBMITTED);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.ACCEPTED);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            ProviderPayoutCallback mismatch = callback("RESULT", "0", "R1", "99");
            ProviderPayoutCallback failure = callback("RESULT", "42", null);
            ProviderPayoutCallback success = callback("RESULT", "0", "R1", "100");
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of(mismatch, failure, success));

            service.applyUnmatched(42L, 3L, "C1");

            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
            assertThat(payout.getResultCode()).isEqualTo("AMOUNT_MISMATCH");
            assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.UNKNOWN);
            assertThat(failure.getDecision()).isEqualTo("IGNORED");
            assertThat(success.getDecision()).isEqualTo("IGNORED");
            verify(outcomes, org.mockito.Mockito.times(1)).publishFinalResult(payout);
        }
    }

    @Nested
    @DisplayName("A correlation ID resolves to the source account of the attempt that holds it, or to nothing")
    class SourceAccount {
        @Test
        void resolvesSourceAccountFromTheAttemptThatHoldsTheCorrelationId() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setSourceAccountId(3L);
            when(attempts.findByProviderCorrelationId("C1")).thenReturn(Optional.of(attempt));

            assertThat(service.resolveSourceAccountId("C1")).contains(3L);
        }

        @Test
        void resolvingAnUnknownCorrelationIdIsEmpty() {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var outcomes = mock(PayoutOutcomePublisher.class);
            var recorder = mock(ProviderInboundMessageRecorder.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), outcomes, recorder);
            when(attempts.findByProviderCorrelationId("C9")).thenReturn(Optional.empty());

            assertThat(service.resolveSourceAccountId("C9")).isEmpty();
        }
    }

    @Nested
    @DisplayName("Applying a stored unmatched callback later: an unknown outcome changes nothing, and a success settles only when the provider never reports an amount")
    class UnmatchedCallbackAppliedLater {
        private final Payout payout = new Payout();
        private final PayoutAttempt attempt = new PayoutAttempt();

        @Test
        void unknownOutcomeChangesNothing() {
            var callback = apply("{\"outcome\":\"UNKNOWN\",\"amountReported\":false}");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
            assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.CALLING);
            assertThat(callback.getDecision()).isEqualTo("IGNORED");
        }

        @Test
        void successWithoutAmountSettlesWhenTheProviderNeverReportsOne() {
            apply("{\"outcome\":\"SUCCESS\",\"amountReported\":false,\"beneficiaryName\":\"JANE DOE\"}");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);
            assertThat(payout.getVerifiedName()).isEqualTo("JANE DOE");
        }

        @Test
        void successMissingAnExpectedAmountStaysUnknown() {
            apply("{\"outcome\":\"SUCCESS\",\"amountReported\":true}");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
        }

        @Test
        void failureSetsResultDescriptionFromCallbackSummary() {
            apply("{\"outcome\":\"FAILURE\",\"description\":\"Insufficient funds in the organisation account\"}");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.FAILED);
            assertThat(payout.getResultDescription()).isEqualTo("Insufficient funds in the organisation account");
        }

        @Test
        void failureWithNoDescriptionInTheSummaryLeavesItNull() {
            apply("{\"outcome\":\"FAILURE\"}");
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.FAILED);
            assertThat(payout.getResultDescription()).isNull();
        }

        private ProviderPayoutCallback apply(String summary) {
            var callbacks = mock(ProviderPayoutCallbackRepository.class);
            var attempts = mock(PayoutAttemptRepository.class);
            var payouts = mock(PayoutRepository.class);
            var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                    Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC),
                    mock(PayoutOutcomePublisher.class), mock(ProviderInboundMessageRecorder.class));
            payout.setId(5L);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setStatus(PayoutStatus.SUBMITTED);
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.CALLING);
            var callback = new ProviderPayoutCallback();
            callback.setMessageType("RESULT");
            callback.setResultCode("0");
            callback.setProviderTransactionId("IM-FT1");
            callback.setDecision("UNMATCHED");
            callback.setPayload(summary);
            when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
            when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                    .thenReturn(List.of(callback));
            service.applyUnmatched(42L, 3L, "C1");
            return callback;
        }
    }
}
