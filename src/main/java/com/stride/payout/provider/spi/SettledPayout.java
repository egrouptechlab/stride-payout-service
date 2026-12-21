package com.stride.payout.provider.spi;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Immediate provider response that is itself definitive settlement evidence. The transaction ID
 * can close the payout without waiting for a separate callback.
 */
@Getter
@EqualsAndHashCode
@RequiredArgsConstructor
public final class SettledPayout implements ProviderDispatchResult {
    private final String providerTransactionId;
    @Override
    public String toString() { return "SettledPayout[redacted]"; }
}
