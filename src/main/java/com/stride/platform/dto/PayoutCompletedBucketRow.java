package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Value;

/**
 * Payouts that ended in one stored hour ({@code day} and {@code hour} are in
 * {@code hibernate.jdbc.time_zone}, i.e. UTC, not EAT), grouped by status and currency, from
 * {@code PayoutDashboardRepository#completedBuckets}. The dashboard rolls these up into its
 * paid-out sums, success rate and series, so the three always agree.
 */
@Value
public class PayoutCompletedBucketRow {
    LocalDate day;
    Integer hour;
    PayoutStatus status;
    String currency;
    Long count;
    BigDecimal amount;
    BigDecimal merchantCharges;
}
