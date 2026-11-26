package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** One payout stuck in an UNKNOWN provider outcome, awaiting ops reconciliation. */
@Getter
@RequiredArgsConstructor
public class PayoutReconciliationResponse {
    private final UUID payoutId;
    private final Long merchantId;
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
}
