package com.stride.payout.provider.spi;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Source selected for a new request or recovered from the first attempt for a replay. The
 * account type lets the method handler reject a source it cannot use for the requested method.
 */
@Getter @RequiredArgsConstructor
public class PayoutRoute {
    private final String sourceIdentifier;
    private final String providerCode;
    private final String accountType;
}
