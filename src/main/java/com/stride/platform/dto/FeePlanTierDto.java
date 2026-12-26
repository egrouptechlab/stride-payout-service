package com.stride.platform.dto;

import com.stride.payout.enums.FeeType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a fee-plan amount band. Its bounds select the tier, while the
 * fixed or percentage rate and optional caps determine the charge within that band.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class FeePlanTierDto {
    private Long id;
    private Long feePlanId;
    private FeeType feeType;
    private BigDecimal minAmount;
    private BigDecimal maxAmount;
    private BigDecimal fixedFee;
    private BigDecimal feePercent;
    private BigDecimal minFee;
    private BigDecimal maxFee;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
