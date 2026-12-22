package com.stride.payout.enums;

/**
 * Status of a {@link com.stride.payout.model.Bank} directory entry and the fixed label for
 * {@code bank.status_description}. Only an ACTIVE bank can be a payout destination.
 */
public enum BankStatus {
    ACTIVE("Available as a payout destination"),
    DISABLED("Disabled; not accepted as a payout destination");

    private final String description;

    BankStatus(String description) { this.description = description; }

    public String description() { return description; }
}
