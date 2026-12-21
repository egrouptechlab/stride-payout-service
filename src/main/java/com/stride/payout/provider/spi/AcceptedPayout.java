package com.stride.payout.provider.spi;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Provider queued the submission and returned a correlation ID. Recipient settlement remains
 * unknown until a definitive callback is matched to that ID.
 */
@Getter
@EqualsAndHashCode
@RequiredArgsConstructor
public final class AcceptedPayout implements ProviderDispatchResult {
    private final String providerCorrelationId;
    @Override
    public String toString() { return "AcceptedPayout[redacted]"; }
}
