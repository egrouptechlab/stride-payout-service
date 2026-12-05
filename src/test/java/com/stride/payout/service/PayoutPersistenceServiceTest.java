package com.stride.payout.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.slf4j.LoggerFactory;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.Logger;
import java.time.LocalDateTime;
import com.stride.payout.provider.spi.SettledPayout;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.UncertainPayout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.PayoutCharge;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.PayoutRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PayoutPersistenceServiceTest {
    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);

    private final PayoutChargeRepository charges = mock(PayoutChargeRepository.class);

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC);

    private final PayoutOutcomePublisher outcomes = mock(PayoutOutcomePublisher.class);

    private final PayoutPersistenceService service = new PayoutPersistenceService(payouts, attempts, charges, clock, outcomes);

    private Payout payout() {
        Payout payout = new Payout();
        payout.setId(5L);
        payout.setStatus(PayoutStatus.PENDING);
        return payout;
    }

    private PayoutAttempt attempt() {
        PayoutAttempt attempt = new PayoutAttempt();
        attempt.setId(7L);
        attempt.setPayoutId(5L);
        attempt.setSourceAccountId(3L);
        attempt.setState(PayoutAttemptState.CALLING);
        return attempt;
    }

    @Nested
    @DisplayName("Creating a payout saves it with its attempt and charge snapshot under the caller's payoutId")
    class Create {
        @Test
        void createsPayoutAttemptAndChargeSnapshotsFromCommand() {
            when(payouts.saveAndFlush(org.mockito.ArgumentMatchers.any(Payout.class))).thenAnswer(invocation -> {
                Payout payout = invocation.getArgument(0);
                payout.setId(5L);
                return payout;
            });
            when(attempts.saveAndFlush(org.mockito.ArgumentMatchers.any(PayoutAttempt.class))).thenAnswer(invocation -> {
                PayoutAttempt attempt = invocation.getArgument(0);
                attempt.setId(7L);
                return attempt;
            });

            PayoutRequestedEvent event = new PayoutRequestedEvent();
            event.setMerchantId(1L);
            event.setMerchantServiceId(2L);
            event.setPayoutAccountId(3L);
            event.setOriginReference("origin-1");
            event.setRecipientIdentifier("254712345678");
            event.setAmount(new BigDecimal("100.00"));
            event.setCurrency("KES");
            ChargeCalculationResult chargeResult = ChargeCalculationResult.builder()
                    .customerCharges(new BigDecimal("5.00"))
                    .merchantCharges(new BigDecimal("2.00"))
                    .resolvedCharges(List.of(ResolvedCharge.builder()
                            .chargeTypeId(4L)
                            .feePlanId(8L)
                            .baseAmount(new BigDecimal("100.00"))
                            .amount(new BigDecimal("5.00"))
                            .paidBy(PaidBy.CUSTOMER)
                            .ledgerAccountCode("PAYOUT_FEE")
                            .build()))
                    .build();

            PreparedPayout prepared = service.create(new PayoutCreationCommand(
                    event, PayoutDestination.builder().recipientIdentifier("recipient-123").destinationType("BANK_ACCOUNT")
                            .deliveryMethod("BANK_TRANSFER").purpose("SALARY").build(),
                    new byte[32], new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE"), chargeResult));

            assertThat(prepared.getPayoutId()).isEqualTo(5L);
            assertThat(prepared.getAttemptId()).isEqualTo(7L);
            assertThat(prepared.getRecipientAmount()).isEqualByComparingTo("95.00");
            ArgumentCaptor<Payout> savedPayout = ArgumentCaptor.forClass(Payout.class);
            verify(payouts).saveAndFlush(savedPayout.capture());
            assertThat(savedPayout.getValue().getDestinationType()).isEqualTo("BANK_ACCOUNT");
            assertThat(savedPayout.getValue().getDestinationAccount()).isEqualTo("recipient-123");
            assertThat(savedPayout.getValue().getDeliveryMethod()).isEqualTo("BANK_TRANSFER");
            assertThat(savedPayout.getValue().getPaymentPurpose()).isEqualTo("SALARY");
            ArgumentCaptor<PayoutCharge> snapshot = ArgumentCaptor.forClass(PayoutCharge.class);
            verify(charges).save(snapshot.capture());
            assertThat(snapshot.getValue().getPayoutId()).isEqualTo(5L);
            assertThat(snapshot.getValue().getChargeTypeId()).isEqualTo(4L);
            assertThat(snapshot.getValue().getAmount()).isEqualByComparingTo("5.00");
        }

        @Test
        void savedPayoutCarriesTheEventsType() {
            when(payouts.saveAndFlush(org.mockito.ArgumentMatchers.any(Payout.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(attempts.saveAndFlush(org.mockito.ArgumentMatchers.any(PayoutAttempt.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            PayoutRequestedEvent event = new PayoutRequestedEvent();
            event.setMerchantId(1L);
            event.setMerchantServiceId(2L);
            event.setPayoutAccountId(3L);
            event.setOriginReference("origin-1");
            event.setRecipientIdentifier("254712345678");
            event.setAmount(new BigDecimal("100.00"));
            event.setCurrency("KES");
            event.setType(PayoutType.REFUND);
            ChargeCalculationResult chargeResult = ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO).resolvedCharges(List.of()).build();

            service.create(new PayoutCreationCommand(event,
                    PayoutDestination.builder().recipientIdentifier("recipient-123").destinationType("BANK_ACCOUNT")
                            .deliveryMethod("BANK_TRANSFER").purpose("SALARY").build(),
                    new byte[32], new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE"), chargeResult));

            ArgumentCaptor<Payout> savedPayout = ArgumentCaptor.forClass(Payout.class);
            verify(payouts).saveAndFlush(savedPayout.capture());
            assertThat(savedPayout.getValue().getPayoutType()).isEqualTo(PayoutType.REFUND);
        }

        @Test
        void savedPayoutCarriesTheEventsMethod() {
            when(payouts.saveAndFlush(org.mockito.ArgumentMatchers.any(Payout.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(attempts.saveAndFlush(org.mockito.ArgumentMatchers.any(PayoutAttempt.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            PayoutRequestedEvent event = new PayoutRequestedEvent();
            event.setMerchantId(1L);
            event.setMerchantServiceId(2L);
            event.setPayoutAccountId(3L);
            event.setOriginReference("origin-1");
            event.setRecipientIdentifier("254712345678");
            event.setAmount(new BigDecimal("100.00"));
            event.setCurrency("KES");
            event.setMethod("mpesa_till");
            ChargeCalculationResult chargeResult = ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO).resolvedCharges(List.of()).build();

            service.create(new PayoutCreationCommand(event,
                    PayoutDestination.builder().recipientIdentifier("recipient-123").destinationType("BANK_ACCOUNT")
                            .deliveryMethod("BANK_TRANSFER").purpose("SALARY").build(),
                    new byte[32], new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE"), chargeResult));

            ArgumentCaptor<Payout> savedPayout = ArgumentCaptor.forClass(Payout.class);
            verify(payouts).saveAndFlush(savedPayout.capture());
            assertThat(savedPayout.getValue().getMethod()).isEqualTo("mpesa_till");
        }

        @Test
        void createUsesTheCallersPayoutId() {
            when(payouts.saveAndFlush(org.mockito.ArgumentMatchers.any(Payout.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            when(attempts.saveAndFlush(org.mockito.ArgumentMatchers.any(PayoutAttempt.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));
            UUID payoutId = UUID.randomUUID();
            PayoutRequestedEvent event = new PayoutRequestedEvent();
            event.setMerchantId(1L);
            event.setMerchantServiceId(2L);
            event.setPayoutAccountId(3L);
            event.setOriginReference("origin-1");
            event.setRecipientIdentifier("254712345678");
            event.setAmount(new BigDecimal("100.00"));
            event.setCurrency("KES");
            event.setPayoutId(payoutId);
            ChargeCalculationResult chargeResult = ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO).resolvedCharges(List.of()).build();

            service.create(new PayoutCreationCommand(event,
                    PayoutDestination.builder().recipientIdentifier("recipient-123").destinationType("BANK_ACCOUNT")
                            .deliveryMethod("BANK_TRANSFER").purpose("SALARY").build(),
                    new byte[32], new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE"), chargeResult));

            ArgumentCaptor<Payout> savedPayout = ArgumentCaptor.forClass(Payout.class);
            verify(payouts).saveAndFlush(savedPayout.capture());
            assertThat(savedPayout.getValue().getPublicId()).isEqualTo(payoutId);
        }
    }

    @Nested
    @DisplayName("An accepted acknowledgement waits for the callback, and transport uncertainty marks the payout UNKNOWN without failing or resending it")
    class ProviderReplies {
        @Test
        void acceptedAcknowledgementWaitsForCallback() {
            Payout payout = payout();
            PayoutAttempt attempt = attempt();
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));

            service.record(5L, 7L, new AcceptedPayout("C1"));

            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
            assertThat(payout.getProviderRequestId()).isEqualTo("C1");
            assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.ACCEPTED);
            verify(outcomes).publishFinalResult(payout);
        }

        @Test
        void transportUncertaintyDoesNotFailOrResendThePayout() {
            Payout payout = payout();
            PayoutAttempt attempt = attempt();
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));

            service.record(5L, 7L, new UncertainPayout("network outcome unavailable"));

            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
            assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.UNKNOWN);
            assertThat(payout.getCompletedAt()).isNull();
            verify(outcomes).publishFinalResult(payout);
        }
    }

    @Nested
    @DisplayName("A worker call abandoned before the cutoff becomes UNKNOWN and is flagged for ops; a late reply still settles it unless it was quarantined")
    class StaleCalls {
        private final LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        private final Payout payout = new Payout();
        private final PayoutAttempt attempt = new PayoutAttempt();

        @Test
        void anAbandonedCallBecomesUnknownAndALateReplyIsStillRecorded() {
            calling(now.minusMinutes(11));
            service.markStale(7L, now.minusMinutes(10));
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
            assertThat(attempt.getResponseCode()).isEqualTo("STALE_CALL");

            service.record(5L, 7L, new SettledPayout("R1"));
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);
        }

        @Test
        void aLateReplyNeverOverridesAQuarantine() {
            calling(now.minusMinutes(11));
            service.markStale(7L, now.minusMinutes(10));
            payout.setResultCode("AMOUNT_MISMATCH");
            service.record(5L, 7L, new SettledPayout("R1"));
            assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
        }

        @Test
        void aRecentCallIsLeftAlone() {
            calling(now.minusMinutes(1));
            service.markStale(7L, now.minusMinutes(10));
            assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.CALLING);
        }

        @Test
        void anAbandonedCallTellsOpsMoneyMayHaveMovedWithTheSearchableFields() {
            calling(now.minusMinutes(11));
            attempt.setProviderCode("IM_KE");
            attempt.setProviderCorrelationId("900000000005");
            Logger logger = (Logger) LoggerFactory.getLogger(ManualIntervention.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                service.markStale(7L, now.minusMinutes(10));
            } finally {
                logger.detachAppender(appender);
            }

            assertThat(appender.list).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                    .startsWith("[Payout][ManualIntervention]")
                    .contains("money may have moved", "Next step:", "payoutId=5", "providerCode=IM_KE",
                            "reference=900000000005", "reason=STALE_CALL");
        }

        private void calling(LocalDateTime startedAt) {
            payout.setId(5L);
            payout.setStatus(PayoutStatus.PENDING);
            attempt.setId(7L);
            attempt.setPayoutId(5L);
            attempt.setState(PayoutAttemptState.CALLING);
            attempt.setStartedAt(startedAt);
            attempt.setNextAttemptAt(startedAt);
            when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
            when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
        }
    }
}
