package com.stride.payout.dto;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One provider callback received for a payout. Deliberately excludes the raw payload and its
 * hash - those are internal/audit-only, the same reasoning stride-collection-service's
 * {@code ReceivedPaymentSummaryDto} gives for dropping the raw callback body.
 */
@Getter
@RequiredArgsConstructor
public class PayoutCallbackResponse {
    private final String messageType;
    private final String providerRequestId;
    private final String providerTransactionId;
    private final String resultCode;
    private final String decision;
    private final String reasonCode;
    private final LocalDateTime createdAt;
}
