package com.stride.payout.enums;

/**
 * Durable payout state and fixed label written to {@code payout_request.status_description}. SUBMITTED
 * waits for an asynchronous provider result; UNKNOWN preserves a possible in-flight payment and
 * cannot be treated as a terminal failure.
 */
public enum PayoutStatus {
    PENDING("Awaiting provider dispatch"),
    SUBMITTED("Awaiting provider result"),
    UNKNOWN("Provider outcome unknown"),
    SUCCESS("Provider confirmed payout"),
    FAILED("Provider reported failure");

    private final String description;

    PayoutStatus(String description) { this.description = description; }

    public String description() { return description; }
}
