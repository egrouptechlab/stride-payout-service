package com.stride.platform.dto;

import com.stride.payout.enums.FeeType;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Supplies the amount bounds and pricing rule when creating or updating a fee-plan tier. The
 * same fields apply to both operations because a tier has no immutable public code.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class FeePlanTierRequest {
    @NotNull
    private FeeType feeType;
    @NotNull
    private BigDecimal minAmount;
    private BigDecimal maxAmount;
    @NotNull
    private BigDecimal fixedFee;
    @NotNull
    private BigDecimal feePercent;
    @NotNull
    private BigDecimal minFee;
    private BigDecimal maxFee;
}
