package com.stride.payout.enums;

/**
 * Status of a {@link com.stride.payout.model.MerchantService} and the fixed label for
 * {@code merchant_service.status_description}. Only an ACTIVE service accepts new payouts.
 */
public enum MerchantServiceStatus {
    ACTIVE("Accepting new payouts"),
    SUSPENDED("Temporarily suspended; new payouts refused"),
    CLOSED("Closed; no longer accepts payouts");

    private final String description;

    MerchantServiceStatus(String description) { this.description = description; }

    public String description() { return description; }
}
