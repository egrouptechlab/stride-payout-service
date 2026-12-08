package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import lombok.Value;

/** How many payouts one provider's attempts left in one status, from {@code PayoutDashboardRepository}. */
@Value
public class PayoutProviderOutcomeRow {
    Long providerId;
    String providerCode;
    String providerName;
    PayoutStatus status;
    Long count;
}
