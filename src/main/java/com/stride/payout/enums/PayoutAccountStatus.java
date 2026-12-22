package com.stride.payout.enums;

/**
 * Status of a {@link com.stride.payout.model.PayoutAccount} and the fixed label for
 * {@code payout_account.status_description}. Only an ACTIVE account can fund a payout.
 */
public enum PayoutAccountStatus {
    ACTIVE("Available to fund payouts"),
    SUSPENDED("Temporarily suspended; cannot fund payouts"),
    INACTIVE("Inactive; cannot fund payouts");

    private final String description;

    PayoutAccountStatus(String description) { this.description = description; }

    public String description() { return description; }
}
