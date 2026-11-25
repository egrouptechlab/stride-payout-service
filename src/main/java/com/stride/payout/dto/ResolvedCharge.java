package com.stride.payout.dto;

import com.stride.payout.enums.PaidBy;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One charge type priced against its selected calculation base. The chosen override, fee plan,
 * payer, and ledger account are carried into a payout charge row before provider dispatch so
 * later pricing changes cannot alter the recorded fee decision.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ResolvedCharge {
    private Long chargeTypeId;
    /**
     * Effective merchant override selected for this charge, or null when a mandatory default
     * supplied the fee plan. Stored in the payout charge snapshot for auditability.
     */
    private Long merchantServiceChargeId;
    private Long feePlanId;
    /**
     * Value used by the chosen tier before applying its rate. A charge based on another charge
     * uses that previously calculated amount instead of the original payout amount.
     */
    private BigDecimal baseAmount;
    private BigDecimal amount;
    private PaidBy paidBy;
    private String payeeRef;
    private String ledgerAccountCode;
}
