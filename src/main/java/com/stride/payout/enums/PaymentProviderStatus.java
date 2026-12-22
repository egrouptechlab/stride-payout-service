package com.stride.payout.enums;

/**
 * Status of a {@link com.stride.payout.model.PaymentProvider} and the fixed label for
 * {@code payment_provider.status_description}. Only an ACTIVE provider is used for dispatch.
 */
public enum PaymentProviderStatus {
    ACTIVE("Available for dispatch"),
    DEGRADED("Degraded; not used for dispatch"),
    INACTIVE("Inactive; not used for dispatch");

    private final String description;

    PaymentProviderStatus(String description) { this.description = description; }

    public String description() { return description; }
}
