package com.stride.payout.provider.spi;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * No trustworthy answer was received after submission may have started. The attempt remains
 * unresolved and cannot be submitted again automatically, avoiding a possible double payment.
 */
@Getter
@EqualsAndHashCode
@RequiredArgsConstructor
public final class UncertainPayout implements ProviderDispatchResult {
    private final String reason;
    @Override
    public String toString() { return "UncertainPayout[redacted]"; }
}
