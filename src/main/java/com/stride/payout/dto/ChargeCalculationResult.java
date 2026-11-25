package com.stride.payout.dto;

import java.math.BigDecimal;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Calculated fees for a payout before provider submission. Totals separate customer and merchant
 * liability, while resolved lines retain the plan and base used for each charge snapshot.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ChargeCalculationResult {
    private BigDecimal customerCharges;
    private BigDecimal merchantCharges;
    private List<ResolvedCharge> resolvedCharges;
}
