package com.stride.payout.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Human-readable names for one payout report row, read live in a single joined query
 * ({@code PayoutRepository#findLookupNamesByIds}) so a portal or ops user sees whose payout it is
 * and which source paid it, not only foreign keys. The constructor is the JPQL constructor
 * expression's target, so field order must match that query's select list.
 */
@Getter
@RequiredArgsConstructor
public class PayoutLookupNames {
    private final Long payoutId;
    private final String merchantTradingName;
    private final String merchantCode;
    private final String serviceCode;
    private final String payoutAccountIdentifier;
    private final String payoutAccountName;
    private final String providerName;
}
