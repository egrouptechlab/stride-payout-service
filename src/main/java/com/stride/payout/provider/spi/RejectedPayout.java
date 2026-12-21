package com.stride.payout.provider.spi;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Provider refusal that proves the payout was not accepted for processing. Its code is stored on
 * the failed payout and included in the result sent to Finance and Notification.
 */
@Getter
@EqualsAndHashCode
@RequiredArgsConstructor
public final class RejectedPayout implements ProviderDispatchResult {
    private final String code;
    private final String description;
    @Override
    public String toString() { return "RejectedPayout[code=" + code + "]"; }
}
