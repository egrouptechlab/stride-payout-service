package com.stride.payout.provider.spi;

import lombok.NonNull;
import lombok.Builder;
import lombok.Getter;

/**
 * Provider-specific destination prepared before persistence. The normalized recipient is used
 * both for the replay fingerprint and provider request; type, method, and purpose are stored on
 * the payout instead of being chosen by the shared dispatch service. Bank and account reference
 * values are set only for destinations that have them.
 */
@Getter
@Builder
public class PayoutDestination {
    @NonNull
    private final String recipientIdentifier;
    @NonNull
    private final String destinationType;
    private final String deliveryMethod;
    @NonNull
    private final String purpose;
    private final String destinationReference;
    private final Long bankId;
    private final String bankCode;
}
