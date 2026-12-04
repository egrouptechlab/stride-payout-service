package com.stride.payout.enums;

/**
 * Lifecycle state of a {@link com.stride.payout.model.FeePlan} and the fixed label written to
 * {@code fee_plan.status_description}. RETIRED plans remain for historical charge rows but can
 * no longer be assigned to a merchant service.
 */
public enum FeePlanStatus {
    ACTIVE("Available for new charge assignments"),
    INACTIVE("Temporarily unavailable for new charge assignments"),
    RETIRED("Retired; no longer assignable");

    private final String description;

    FeePlanStatus(String description) { this.description = description; }

    public String description() { return description; }
}
