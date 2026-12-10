package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One cross-merchant payout report row, with its merchant, service, payout account and provider
 * names joined in by {@code PayoutReportRepository#findAllWithFilters}. The constructor is that
 * query's JPQL constructor target, so field order must match its select list.
 */
@Getter
@RequiredArgsConstructor
public class PayoutReportRowDto {
    private final UUID payoutId;
    private final Long merchantId;
    private final String merchantTradingName;
    private final String merchantCode;
    private final String serviceCode;
    private final String merchantTransactionReference;
    private final String destinationType;
    private final String destinationAccount;
    private final String recipientName;
    private final String payoutAccountIdentifier;
    private final String payoutAccountName;
    private final String providerCode;
    private final String providerName;
    private final BigDecimal amount;
    private final String currency;
    private final BigDecimal customerCharges;
    private final BigDecimal merchantCharges;
    private final String providerRequestId;
    private final String providerTransactionId;
    private final LocalDateTime createdAt;
    private final LocalDateTime submittedAt;
    private final LocalDateTime completedAt;
    private final LocalDateTime updatedAt;
    private final PayoutStatus status;
    private final String statusDescription;
    /** The provider's own result code for a terminal payout (e.g. {@code SFC_IC0003}), null until one exists. */
    private final String resultCode;
    /** The provider's own reason for a terminal payout (e.g. "Receiver party is invalid"), null until one exists. */
    private final String resultDescription;
    private final PayoutType payoutType;
}
