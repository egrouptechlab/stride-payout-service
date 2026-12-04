package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.Payout;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.PayoutCharge;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

class PayoutOutcomePublisherTest {
    private final PayoutOutboxWriter outbox = mock(PayoutOutboxWriter.class);

    private final MerchantRepository merchants = mock(MerchantRepository.class);

    private final PayoutChargeRepository charges = mock(PayoutChargeRepository.class);

    private final PayoutOutcomePublisher publisher = new PayoutOutcomePublisher(outbox, merchants, charges);

    private Logger logger;

    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void captureLogs() {
        logger = (Logger) LoggerFactory.getLogger(PayoutOutcomePublisher.class);
        logger.setLevel(Level.DEBUG);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void stopCapturing() {
        logger.detachAppender(logs);
    }

    private String logMessages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private Payout payout() {
        Payout payout = new Payout();
        payout.setId(42L);
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantId(12L);
        payout.setPayoutAccountId(3L);
        payout.setMerchantTransactionReference("merchant-1");
        payout.setDestinationAccount("+254712345678");
        payout.setAmount(new BigDecimal("100.00"));
        payout.setCurrency("KES");
        Merchant merchant = new Merchant();
        merchant.setOrganisationId(99L);
        when(merchants.findById(12L)).thenReturn(Optional.of(merchant));
        return payout;
    }

    @Nested
    @DisplayName("A final payout result publishes separate Finance and notification events, and an unresolved payout publishes nothing")
    class FinalResults {
        @Test
        void publishesDistinctFinanceAndNotificationPayloadsForFinalResult() {
            Payout payout = payout();
            payout.setStatus(PayoutStatus.SUCCESS);
            payout.setCustomerCharges(new BigDecimal("5.00"));
            payout.setMerchantCharges(new BigDecimal("2.00"));
            payout.setPayoutType(PayoutType.REVERSAL);
            PayoutCharge charge = new PayoutCharge();
            charge.setChargeTypeId(1L);
            charge.setAmount(new BigDecimal("2.00"));
            charge.setPaidBy(PaidBy.MERCHANT);
            charge.setLedgerAccountCode("FEE_REVENUE");
            when(charges.findByPayoutIdOrderByIdAsc(42L)).thenReturn(List.of(charge));
            publisher.publishFinalResult(payout);

            ArgumentCaptor<PayoutMessageEvent> captured = ArgumentCaptor.forClass(PayoutMessageEvent.class);
            verify(outbox, org.mockito.Mockito.times(2)).write(captured.capture());
            assertThat(captured.getAllValues()).extracting(PayoutMessageEvent::getEventType)
                    .containsExactly(PayoutOutcomePublisher.FINANCE_EVENT, PayoutOutcomePublisher.NOTIFICATION_EVENT);
            FinancePayoutResult finance = (FinancePayoutResult) captured.getAllValues().getFirst().getPayload();
            NotificationPayoutResult notification = (NotificationPayoutResult) captured.getAllValues().get(1).getPayload();
            assertThat(finance.getCurrency()).isEqualTo("KES");
            assertThat(finance.getRecipientAmount()).isEqualByComparingTo("95.00");
            assertThat(finance.getMerchantCharges()).isEqualByComparingTo("2.00");
            assertThat(finance.getTotalDebit()).isEqualByComparingTo("102.00");
            assertThat(finance.getOrganisationId()).isEqualTo(99L);
            assertThat(finance.getPayoutAccountId()).isEqualTo(3L);
            assertThat(finance.getPayoutType()).isEqualTo(PayoutType.REVERSAL);
            assertThat(finance.getCharges()).hasSize(1);
            assertThat(finance.getCharges().getFirst().ledgerAccountCode()).isEqualTo("FEE_REVENUE");
            assertThat(notification.getRecipientIdentifier()).isEqualTo("+254712345678");
        }

        @Test
        void publishFinalResultLogsWhichEventTypesWereRaised() {
            Payout payout = payout();
            payout.setStatus(PayoutStatus.SUCCESS);
            payout.setCustomerCharges(new BigDecimal("5.00"));
            payout.setMerchantCharges(new BigDecimal("2.00"));
            when(charges.findByPayoutIdOrderByIdAsc(42L)).thenReturn(List.of());

            publisher.publishFinalResult(payout);

            assertThat(logMessages()).contains("[Payout][ResultPublished]", String.valueOf(payout.getId()),
                    payout.getStatus().name(), PayoutOutcomePublisher.FINANCE_EVENT,
                    PayoutOutcomePublisher.NOTIFICATION_EVENT);
        }

        @Test
        void doesNotPublishUnresolvedPayout() {
            Payout payout = payout();
            payout.setStatus(PayoutStatus.UNKNOWN);
            publisher.publishFinalResult(payout);
            verify(outbox, never()).write(org.mockito.ArgumentMatchers.any());
        }
    }

    @Nested
    @DisplayName("A Collection result is published only for suspense refunds, never for merchant API or general payouts")
    class CollectionResults {
        @Test
        void publishesCollectionResultOnlyForSuspenseRefunds() {
            Payout payout = payout();
            payout.setMerchantTransactionReference("suspense_case:42");
            payout.setChannel("SYSTEM");
            payout.setStatus(PayoutStatus.FAILED);

            publisher.publishFinalResult(payout);

            ArgumentCaptor<PayoutMessageEvent> captured = ArgumentCaptor.forClass(PayoutMessageEvent.class);
            verify(outbox, org.mockito.Mockito.times(3)).write(captured.capture());
            assertThat(captured.getAllValues()).extracting(PayoutMessageEvent::getEventType)
                    .contains(PayoutOutcomePublisher.COLLECTION_EVENT);
            CollectionPayoutResult result = (CollectionPayoutResult) captured.getAllValues().get(2).getPayload();
            assertThat(result.getOriginReference()).isEqualTo("suspense_case:42");
            assertThat(result.getStatus()).isEqualTo(PayoutStatus.FAILED);
        }

        @Test
        void merchantApiReferenceDoesNotPublishCollectionResult() {
            Payout payout = payout();
            payout.setMerchantTransactionReference("suspense_case:42");
            payout.setChannel("API");
            payout.setStatus(PayoutStatus.SUCCESS);

            publisher.publishFinalResult(payout);

            ArgumentCaptor<PayoutMessageEvent> captured = ArgumentCaptor.forClass(PayoutMessageEvent.class);
            verify(outbox, org.mockito.Mockito.times(2)).write(captured.capture());
            assertThat(captured.getAllValues()).extracting(PayoutMessageEvent::getEventType)
                    .doesNotContain(PayoutOutcomePublisher.COLLECTION_EVENT);
        }

        @Test
        void doesNotPublishCollectionResultForGeneralPayouts() {
            Payout payout = payout();
            payout.setStatus(PayoutStatus.SUCCESS);

            publisher.publishFinalResult(payout);

            ArgumentCaptor<PayoutMessageEvent> captured = ArgumentCaptor.forClass(PayoutMessageEvent.class);
            verify(outbox, org.mockito.Mockito.times(2)).write(captured.capture());
            assertThat(captured.getAllValues()).extracting(PayoutMessageEvent::getEventType)
                    .doesNotContain(PayoutOutcomePublisher.COLLECTION_EVENT);
        }
    }
}
