package com.stride.payout.util;

import com.stride.payout.enums.NotificationType;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.publish.CommunicationRequestPayload;
import com.stride.payout.messaging.publish.CommunicationRequestPayload.NotificationEnvelope;
import com.stride.payout.messaging.publish.FinancePayoutResult;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutCharge;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * Maps a terminal payout to Finance, Communication, and merchant webhook event contracts.
 * Customer charges reduce recipient amount, while merchant charges are added to total debit;
 * no consumer receives the mutable JPA entity itself.
 */
@UtilityClass
public class PayoutEventPayloads {
    private static final String MOBILE_MONEY_DESTINATION = "MOBILE_MONEY";
    private static final String BANK_ACCOUNT_DESTINATION = "BANK_ACCOUNT";
    private static final String AMOUNT_PATTERN = "#,##0.##";

    public FinancePayoutResult buildFinanceResult(Payout payout, Long organisationId, List<PayoutCharge> charges) {
        FinancePayoutResult event = new FinancePayoutResult();
        event.setPayoutId(payout.getPublicId());
        event.setMerchantId(payout.getMerchantId());
        event.setOrganisationId(organisationId);
        event.setPayoutAccountId(payout.getPayoutAccountId());
        event.setOriginReference(payout.getMerchantTransactionReference());
        event.setAmount(payout.getAmount());
        event.setRecipientAmount(calculateRecipientAmount(payout));
        event.setCustomerCharges(zeroIfNull(payout.getCustomerCharges()));
        event.setMerchantCharges(zeroIfNull(payout.getMerchantCharges()));
        event.setTotalDebit(payout.getAmount().add(zeroIfNull(payout.getMerchantCharges())));
        event.setCurrency(payout.getCurrency());
        event.setStatus(payout.getStatus());
        event.setPayoutType(payout.getPayoutType());
        event.setProviderTransactionId(payout.getProviderTransactionId());
        event.setFailureCode(payout.getResultCode());
        event.setCharges(charges.stream().map(charge -> new FinancePayoutResult.Charge(
                charge.getChargeTypeId(), charge.getAmount(), charge.getPaidBy(),
                charge.getLedgerAccountCode(), charge.getPayeeRef())).toList());
        return event;
    }

    /**
     * Builds a rendered communication request for a successful payout, or empty when the
     * destination type is unrecognised or the recipient it needs is missing. A mobile money
     * destination gets an SMS to the payee's own number; a bank account destination notifies the
     * merchant by email instead, since the money landed in the merchant's own account.
     */
    public Optional<CommunicationRequestPayload> buildCommunicationRequest(Payout payout, Merchant merchant, String senderName) {
        Optional<NotificationEnvelope> envelope = switch (payout.getDestinationType()) {
            case MOBILE_MONEY_DESTINATION -> buildMobileMoneyEnvelope(payout);
            case BANK_ACCOUNT_DESTINATION -> buildMerchantEmailEnvelope(payout, merchant);
            default -> Optional.empty();
        };
        return envelope.map(value -> CommunicationRequestPayload.builder()
                .senderName(senderName)
                .referenceNumber("payout:" + payout.getPublicId())
                .envelope(List.of(value))
                .build());
    }

    /**
     * Builds the merchant-facing {@code data} payload for a {@code PAYOUT_SUCCESS} /
     * {@code PAYOUT_FAILED} webhook. Carries only what a merchant needs to reconcile the payout —
     * no ledger codes, payee refs, organisation ID, payout account ID, destination account, or
     * recipient name. {@code providerTransactionId} is present only on {@code SUCCESS};
     * {@code failureCode}/{@code failureDescription} only on {@code FAILED}.
     */
    public Map<String, Object> buildMerchantWebhookPayload(Payout payout) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("payoutId", payout.getPublicId());
        data.put("merchantTransactionId", payout.getMerchantTransactionReference());
        data.put("status", payout.getStatus());
        data.put("amount", payout.getAmount());
        data.put("currency", payout.getCurrency());
        data.put("recipientAmount", calculateRecipientAmount(payout));
        data.put("completedAt", payout.getCompletedAt());
        if (payout.getStatus() == PayoutStatus.SUCCESS) {
            data.put("providerTransactionId", payout.getProviderTransactionId());
        } else if (payout.getStatus() == PayoutStatus.FAILED) {
            data.put("failureCode", payout.getResultCode());
            data.put("failureDescription", payout.getResultDescription());
        }
        return data;
    }

    private Optional<NotificationEnvelope> buildMobileMoneyEnvelope(Payout payout) {
        if (isBlank(payout.getDestinationAccount())) {
            return Optional.empty();
        }
        String recipient = payout.getRecipientName() != null ? payout.getRecipientName() : payout.getDestinationAccount();
        String message = "You have received %s %s from %s. Ref: %s.".formatted(
                payout.getCurrency(), formatAmount(calculateRecipientAmount(payout)), recipient,
                payout.getMerchantTransactionReference());
        return Optional.of(new NotificationEnvelope(payout.getDestinationAccount(), null, message, NotificationType.SMS));
    }

    private Optional<NotificationEnvelope> buildMerchantEmailEnvelope(Payout payout, Merchant merchant) {
        if (merchant == null || isBlank(merchant.getEmail())) {
            return Optional.empty();
        }
        String message = "Your payout of %s %s has been sent to your bank account. Ref: %s.".formatted(
                payout.getCurrency(), formatAmount(calculateRecipientAmount(payout)), payout.getMerchantTransactionReference());
        return Optional.of(new NotificationEnvelope(null, merchant.getEmail(), message, NotificationType.EMAIL));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String formatAmount(BigDecimal amount) {
        return new DecimalFormat(AMOUNT_PATTERN, DecimalFormatSymbols.getInstance(Locale.ENGLISH)).format(amount);
    }

    private BigDecimal calculateRecipientAmount(Payout payout) {
        return payout.getAmount().subtract(zeroIfNull(payout.getCustomerCharges()));
    }

    private BigDecimal zeroIfNull(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
