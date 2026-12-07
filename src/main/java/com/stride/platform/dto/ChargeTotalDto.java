package com.stride.platform.dto;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Charge amount summed per currency, by {@code PayoutChargeReportRepository#sumAmountByCurrency}. */
@Getter
@RequiredArgsConstructor
public class ChargeTotalDto {
    private final String currency;
    private final BigDecimal totalAmount;
}
