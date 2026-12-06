package com.stride.payout.service;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/**
 * Validates merchant API request fields before any route lookup. Provider method handlers
 * validate currency, source type, and recipient format before persistence.
 */
@Component
public class PayoutRequestValidator {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999");

    /**
     * Checks fields common to every payout request before any route lookup. Provider handlers
     * then apply their own currency, amount-unit, source, and recipient rules.
     */
    public void validate(PayoutRequestedEvent event) {
        validateIdentity(event);
        validateRequestDetails(event);
    }

    /** A submission must carry the identity and charges Finance reserved against. */
    public void validateFunding(PayoutRequestedEvent event) {
        if (event == null || event.getPayoutId() == null || event.getQuotedCustomerCharges() == null
                || event.getQuotedMerchantCharges() == null) {
            throw new IllegalArgumentException("payoutId and quoted charges are required");
        }
    }

    private void validateIdentity(PayoutRequestedEvent event) {
        if (!hasRequiredIds(event)) {
            throw new IllegalArgumentException("payout identity fields are required");
        }
    }

    private void validateRequestDetails(PayoutRequestedEvent event) {
        if (isBlank(event.getOriginReference()) || event.getOriginReference().length() > 64) {
            throw new IllegalArgumentException("invalid originReference");
        }
        boolean recipientMissing = isBlank(event.getRecipientIdentifier()) && event.getType() != PayoutType.REVERSAL;
        if (isBlank(event.getMethod()) || recipientMissing || isBlank(event.getCurrency())) {
            throw new IllegalArgumentException("payout method, recipient, and currency are required");
        }
        if (!isValidAmount(event.getAmount())) {
            throw new IllegalArgumentException("invalid payout amount");
        }
        if (isBlank(event.getReference()) || event.getReference().length() > 100) {
            throw new IllegalArgumentException("invalid payout reference");
        }
        if (event.getRecipientName() != null && event.getRecipientName().length() > 120) {
            throw new IllegalArgumentException("recipient name too long");
        }
    }

    private boolean hasRequiredIds(PayoutRequestedEvent event) {
        return event != null && isPositiveId(event.getMerchantId())
                && isPositiveId(event.getMerchantServiceId()) && isPositiveId(event.getPayoutAccountId());
    }

    private boolean isValidAmount(BigDecimal amount) {
        return amount != null && amount.signum() > 0
                && amount.stripTrailingZeros().scale() <= 2 && amount.compareTo(MAX_AMOUNT) <= 0;
    }

    private boolean isPositiveId(Long id) { return id != null && id > 0; }
    private boolean isBlank(String value) { return value == null || value.isBlank(); }
}
