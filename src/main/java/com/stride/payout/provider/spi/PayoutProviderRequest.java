package com.stride.payout.provider.spi;

import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/**
 * Committed payout details passed to a provider adapter. The source identifies the configured
 * sending account; the recipient is normalized before this object is created. Diagnostic output
 * omits the recipient and merchant reference.
 */
@Getter
@Setter
public class PayoutProviderRequest {
    private long payoutId;
    private String originReference;
    private String sourceIdentifier;
    private String recipientIdentifier;
    private BigDecimal amount;
    private String currency;
    private String purpose;
    private String reference;
    private String destinationType;
    private String bankCode;
    private String accountReference;
    private String recipientName;
    private PayoutType type;

    /**
     * Rejects incomplete commands before a provider network call. The amount is the net amount
     * sent to the recipient after customer-paid charges, and must be positive whole units.
     */
    public void validate() {
        if (payoutId <= 0) throw new IllegalArgumentException("payoutId must be positive");
        requireText(originReference, "originReference");
        requireText(sourceIdentifier, "sourceIdentifier");
        requireText(recipientIdentifier, "recipientIdentifier");
        requireText(currency, "currency");
        requireText(purpose, "purpose");
        requireText(reference, "reference");
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("amount must be positive whole units");
        }
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
    }

    @Override
    public String toString() {
        return "PayoutProviderRequest[payoutId=" + payoutId + ", recipient=redacted]";
    }
}
