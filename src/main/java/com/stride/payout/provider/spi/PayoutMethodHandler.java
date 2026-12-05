package com.stride.payout.provider.spi;

import java.util.Set;

/**
 * Defines the request rules for one provider and its supported method names. Implementations
 * check the selected source account, currency, and recipient before payout creation, then return
 * the destination values that dispatch and replay must use consistently.
 */
public interface PayoutMethodHandler {
    String providerCode();

    Set<String> supportedMethods();

    /**
     * Validates the selected source and request, then returns the normalized recipient and stored
     * destination fields. A rejection must happen before the first attempt is persisted.
     */
    PayoutDestination prepareDestination(PayoutMethodRequest request, PayoutRoute route);

    /** Normalizes replay identity without consulting current account or bank eligibility. */
    PayoutDestination prepareReplayDestination(PayoutMethodRequest request);
}
