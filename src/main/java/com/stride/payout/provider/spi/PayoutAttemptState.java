package com.stride.payout.provider.spi;

/**
 * Lifecycle of a single provider submission. Only PREPARED can be claimed for dispatch. UNKNOWN
 * means the provider may have received the call, so another submission requires reconciliation.
 */
public enum PayoutAttemptState {
    PREPARED,
    CALLING,
    ACCEPTED,
    UNKNOWN,
    REJECTED,
    SETTLED;

    public boolean canDispatch() {
        return this == PREPARED;
    }

    public boolean canApplyResult() {
        return this == CALLING || this == ACCEPTED || this == UNKNOWN;
    }

    public boolean isTerminal() {
        return this == REJECTED || this == SETTLED;
    }
}
