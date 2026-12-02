package com.stride.payout.dto;

import com.stride.payout.enums.PayoutStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Full merchant-facing payout report row, used by both the get-by-id read and the list report.
 * {@code merchantTransactionId} keeps the name {@link PayoutRequestResponse} already uses for the
 * same value, so an existing get-by-id caller sees only additional fields, not a rename.
 */
@Getter
@RequiredArgsConstructor
public class PayoutSummaryResponse {
    private final UUID payoutId;
    private final String merchantTransactionId;
    private final PayoutStatus status;
    private final String statusDescription;
    private final String destinationType;
    private final String destinationAccount;
    private final String payoutAccountIdentifier;
    private final String serviceCode;
    private final String payoutAccountName;
    private final String providerName;
    private final String merchantTradingName;
    private final String merchantCode;
    private final BigDecimal amount;
    private final String currency;
    private final BigDecimal customerCharges;
    private final BigDecimal merchantCharges;
    private final LocalDateTime submittedAt;
    private final LocalDateTime completedAt;
}
