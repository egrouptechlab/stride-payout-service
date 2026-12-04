package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One payout stuck in an UNKNOWN provider outcome, awaiting ops reconciliation. Carries the
 * merchant, service and source-account names so ops can act on a row across merchants without
 * resolving IDs elsewhere.
 */
@Getter
@RequiredArgsConstructor
public class PayoutReconciliationResponse {
    private final UUID payoutId;
    private final Long merchantId;
    private final String merchantTradingName;
    private final String merchantCode;
    private final String serviceCode;
    private final String merchantTransactionReference;
    private final String destinationType;
    private final String destinationAccount;
    private final BigDecimal amount;
    private final String currency;
    private final String providerRequestId;
    private final String providerTransactionId;
    private final LocalDateTime submittedAt;
    private final PayoutStatus status;
    private final String statusDescription;
    private final PayoutType payoutType;
    private final String payoutAccountIdentifier;
    private final String payoutAccountName;
    private final String providerName;
}
