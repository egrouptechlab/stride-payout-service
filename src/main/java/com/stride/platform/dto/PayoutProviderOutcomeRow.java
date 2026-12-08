package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;

/** How many payouts one provider's attempts left in one status, from {@code PayoutDashboardRepository}. */
public record PayoutProviderOutcomeRow(Long providerId, String providerCode, String providerName,
        PayoutStatus status, Long count) {
}
