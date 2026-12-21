package com.stride.payout.service;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Persisted payout and first attempt ready for a guarded provider call. The recipient amount is
 * requested amount less customer-paid charges, fixed before the attempt is claimed.
 */
@Getter
@RequiredArgsConstructor
public class PreparedPayout {
    private final Long payoutId;
    private final Long attemptId;
    private final String providerCode;
    private final String sourceIdentifier;
    private final BigDecimal recipientAmount;
}
