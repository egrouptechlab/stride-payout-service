package com.stride.platform.dto;

import java.math.BigDecimal;

/** What one merchant was paid out in one currency, from {@code PayoutDashboardRepository#paidByMerchant}. */
public record PayoutMerchantPaidRow(Long merchantId, String merchantName, String currency, Long count,
        BigDecimal amount) {
}
