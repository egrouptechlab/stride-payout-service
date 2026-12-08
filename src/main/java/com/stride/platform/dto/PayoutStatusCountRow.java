package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import lombok.Value;

/** How many payouts are in one status, from {@code PayoutDashboardRepository#submittedByStatus}. */
@Value
public class PayoutStatusCountRow {
    PayoutStatus status;
    Long count;
}
