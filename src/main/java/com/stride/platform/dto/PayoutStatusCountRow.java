package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;

/** How many payouts are in one status, from {@code PayoutDashboardRepository#submittedByStatus}. */
public record PayoutStatusCountRow(PayoutStatus status, Long count) {
}
