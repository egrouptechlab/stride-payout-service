package com.stride.platform.dto;

import com.stride.payout.enums.MerchantServiceStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One of a merchant's payout services with its limits and status. A null {@code approvalThreshold}
 * means payouts on the service need no approval step.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantServiceConfigDto {
    private Long id;
    private Long merchantId;
    private String serviceCode;
    private BigDecimal minAmount;
    private BigDecimal maxAmount;
    private BigDecimal dailyLimit;
    private BigDecimal approvalThreshold;
    private MerchantServiceStatus status;
    private String statusDescription;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
