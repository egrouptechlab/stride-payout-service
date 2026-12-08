package com.stride.platform.dto;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One currency's sums over every payout matching the ops report's filters (not just the page),
 * from {@code PayoutReportRepository#sumByCurrency}. The constructor is that query's JPQL
 * constructor target, so field order must match its select list.
 */
@Getter
@RequiredArgsConstructor
public class PayoutTotalDto {
    private final String currency;
    private final BigDecimal totalAmount;
    private final BigDecimal customerCharges;
    private final BigDecimal merchantCharges;
}
