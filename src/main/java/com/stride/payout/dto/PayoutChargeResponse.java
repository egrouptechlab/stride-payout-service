package com.stride.payout.dto;

import com.stride.payout.enums.PaidBy;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One charge line applied to a payout at creation time, with its charge type's code and name joined
 * in by {@code PayoutChargeRepository#findChargeResponsesByPayoutId}. The constructor is that
 * query's JPQL constructor target, so field order must match its select list.
 */
@Getter
@RequiredArgsConstructor
public class PayoutChargeResponse {
    private final String chargeTypeCode;
    private final String chargeTypeName;
    private final BigDecimal baseAmount;
    private final BigDecimal amount;
    private final PaidBy paidBy;
    private final String ledgerAccountCode;
}
