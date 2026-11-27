package com.stride.payout.dto;

import com.stride.payout.enums.PaidBy;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** One charge line applied to a payout at creation time. */
@Getter
@RequiredArgsConstructor
public class PayoutChargeResponse {
    private final String chargeTypeCode;
    private final BigDecimal baseAmount;
    private final BigDecimal amount;
    private final PaidBy paidBy;
    private final String ledgerAccountCode;
}
