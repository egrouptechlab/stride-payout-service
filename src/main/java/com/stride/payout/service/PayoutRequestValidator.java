package com.stride.payout.service;

import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/**
 * Validates request fields shared by Collection messages and merchant API calls. Provider method
 * handlers validate currency, source type, and recipient format before persistence.
 */
@Component
public class PayoutRequestValidator {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999");

    /**
     * Checks fields common to API and Collection requests before any route lookup. Provider
     * handlers then apply their own currency, amount-unit, source, and recipient rules.
     */
    public void validate(PayoutRequestedEvent event) {
        validateIdentity(event);
        validateRequestDetails(event);
    }

    private void validateIdentity(PayoutRequestedEvent event) {
        if (!hasRequiredIds(event)) {
            throw new IllegalArgumentException("payout identity fields are required");
        }
    }

    private void validateRequestDetails(PayoutRequestedEvent event) {
        if (blank(event.getOriginReference()) || event.getOriginReference().length() > 64) {
            throw new IllegalArgumentException("invalid originReference");
        }
        if (blank(event.getMethod()) || blank(event.getRecipientIdentifier()) || blank(event.getCurrency())) {
            throw new IllegalArgumentException("payout method, recipient, and currency are required");
        }
        if (!validAmount(event.getAmount())) {
            throw new IllegalArgumentException("invalid payout amount");
        }
        if (blank(event.getReference()) || event.getReference().length() > 100) {
            throw new IllegalArgumentException("invalid payout reference");
        }
        if (event.getRecipientName() != null && event.getRecipientName().length() > 120) {
            throw new IllegalArgumentException("recipient name too long");
        }
    }

    private boolean hasRequiredIds(PayoutRequestedEvent event) {
        return event != null && positive(event.getMerchantId())
                && positive(event.getMerchantServiceId()) && positive(event.getPayoutAccountId());
    }

    private boolean validAmount(BigDecimal amount) {
        return amount != null && amount.signum() > 0
                && amount.stripTrailingZeros().scale() <= 2 && amount.compareTo(MAX_AMOUNT) <= 0;
    }

    private boolean positive(Long id) { return id != null && id > 0; }
    private boolean blank(String value) { return value == null || value.isBlank(); }
}
