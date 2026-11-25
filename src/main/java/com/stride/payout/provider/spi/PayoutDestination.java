package com.stride.payout.provider.spi;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Provider-specific destination prepared before persistence. The normalized recipient is used
 * both for the replay fingerprint and provider request; type, method, and purpose are stored on
 * the payout instead of being chosen by the shared dispatch service.
 */
@Getter
@RequiredArgsConstructor
public class PayoutDestination {
    private final String recipientIdentifier;
    private final String destinationType;
    private final String deliveryMethod;
    private final String purpose;
}
