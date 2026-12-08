package com.stride.platform.dto;

import java.math.BigDecimal;
import lombok.Value;

/** What one merchant was paid out in one currency, from {@code PayoutDashboardRepository#paidByMerchant}. */
@Value
public class PayoutMerchantPaidRow {
    Long merchantId;
    String merchantName;
    String currency;
    Long count;
    BigDecimal amount;
}
