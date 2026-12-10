package com.stride.payout.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.stride.payout.enums.NotificationType;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.publish.CommunicationRequestPayload;
import com.stride.payout.messaging.publish.CommunicationRequestPayload.NotificationEnvelope;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PayoutEventPayloadsTest {
    private static final String SENDER_NAME = "Stride Pay";

    private Payout payout(String destinationType, String destinationAccount) {
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantId(1L);
        payout.setMerchantTransactionReference("REF-1");
        payout.setDestinationType(destinationType);
        payout.setDestinationAccount(destinationAccount);
        payout.setAmount(new BigDecimal("1000.00"));
        payout.setCustomerCharges(BigDecimal.ZERO);
        payout.setMerchantCharges(BigDecimal.ZERO);
        payout.setCurrency("KES");
        payout.setStatus(PayoutStatus.SUCCESS);
        return payout;
    }

    private Merchant merchant(String email) {
        Merchant merchant = new Merchant();
        merchant.setEmail(email);
        return merchant;
    }

    @Test
    void mobileMoneyDestinationSendsSmsToDestinationAccount() {
        Payout payout = payout("MOBILE_MONEY", "254712345678");

        Optional<CommunicationRequestPayload> result =
                PayoutEventPayloads.buildCommunicationRequest(payout, merchant(null), SENDER_NAME);

        assertThat(result).isPresent();
        CommunicationRequestPayload payload = result.get();
        assertThat(payload.getSenderName()).isEqualTo(SENDER_NAME);
        assertThat(payload.getReferenceNumber()).isEqualTo("payout:" + payout.getPublicId());
        assertThat(payload.getEnvelope()).hasSize(1);
        NotificationEnvelope envelope = payload.getEnvelope().get(0);
        assertThat(envelope.getMobileNumber()).isEqualTo("254712345678");
        assertThat(envelope.getEmail()).isNull();
        assertThat(envelope.getNotificationType()).isEqualTo(NotificationType.SMS);
        assertThat(envelope.getMessage()).contains("KES", "1,000", "REF-1");
    }

    @Test
    void bankAccountDestinationSendsEmailToMerchant() {
        Payout payout = payout("BANK_ACCOUNT", "0123456789");

        Optional<CommunicationRequestPayload> result =
                PayoutEventPayloads.buildCommunicationRequest(payout, merchant("merchant@example.com"), SENDER_NAME);

        assertThat(result).isPresent();
        NotificationEnvelope envelope = result.get().getEnvelope().get(0);
        assertThat(envelope.getMobileNumber()).isNull();
        assertThat(envelope.getEmail()).isEqualTo("merchant@example.com");
        assertThat(envelope.getNotificationType()).isEqualTo(NotificationType.EMAIL);
    }

    @Test
    void bankAccountDestinationSkipsWhenMerchantHasNoEmail() {
        Payout payout = payout("BANK_ACCOUNT", "0123456789");

        Optional<CommunicationRequestPayload> result =
                PayoutEventPayloads.buildCommunicationRequest(payout, merchant(null), SENDER_NAME);

        assertThat(result).isEmpty();
    }

    @Test
    void mobileMoneyDestinationSkipsWhenDestinationAccountIsBlank() {
        Payout payout = payout("MOBILE_MONEY", " ");

        Optional<CommunicationRequestPayload> result =
                PayoutEventPayloads.buildCommunicationRequest(payout, merchant(null), SENDER_NAME);

        assertThat(result).isEmpty();
    }

    @Test
    void unknownDestinationTypeSkips() {
        Payout payout = payout("CASH_PICKUP", "0123456789");

        Optional<CommunicationRequestPayload> result =
                PayoutEventPayloads.buildCommunicationRequest(payout, merchant("merchant@example.com"), SENDER_NAME);

        assertThat(result).isEmpty();
    }

    @Test
    void successPayoutPayloadCarriesProviderTransactionIdAndOmitsFailureFields() {
        Payout payout = payout("MOBILE_MONEY", "254712345678");
        payout.setStatus(PayoutStatus.SUCCESS);
        payout.setProviderTransactionId("PTX-1");
        payout.setCompletedAt(LocalDateTime.of(2026, 12, 10, 9, 0));

        Map<String, Object> data = PayoutEventPayloads.buildMerchantWebhookPayload(payout);

        assertThat(data).containsEntry("payoutId", payout.getPublicId());
        assertThat(data).containsEntry("merchantTransactionId", "REF-1");
        assertThat(data).containsEntry("status", PayoutStatus.SUCCESS);
        assertThat(data).containsEntry("amount", new BigDecimal("1000.00"));
        assertThat(data).containsEntry("currency", "KES");
        assertThat(data).containsEntry("recipientAmount", new BigDecimal("1000.00"));
        assertThat(data).containsEntry("completedAt", LocalDateTime.of(2026, 12, 10, 9, 0));
        assertThat(data).containsEntry("providerTransactionId", "PTX-1");
        assertThat(data).doesNotContainKeys("failureCode", "failureDescription");
    }

    @Test
    void failedPayoutPayloadCarriesFailureFieldsAndOmitsProviderTransactionId() {
        Payout payout = payout("MOBILE_MONEY", "254712345678");
        payout.setStatus(PayoutStatus.FAILED);
        payout.setResultCode("INSUFFICIENT_FUNDS");
        payout.setResultDescription("Provider declined the request");

        Map<String, Object> data = PayoutEventPayloads.buildMerchantWebhookPayload(payout);

        assertThat(data).containsEntry("failureCode", "INSUFFICIENT_FUNDS");
        assertThat(data).containsEntry("failureDescription", "Provider declined the request");
        assertThat(data).doesNotContainKey("providerTransactionId");
    }
}
