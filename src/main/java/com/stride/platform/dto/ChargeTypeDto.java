package com.stride.platform.dto;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.PaidBy;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a charge definition. The payer default and calculation order
 * describe how a configured service charge will be applied during payout pricing.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ChargeTypeDto {
    private Long id;
    private String code;
    private String name;
    private ChargeCategory category;
    private String ledgerAccountCode;
    private CalculationBase calculationBase;
    private Long baseChargeTypeId;
    private boolean mandatory;
    private Long defaultFeePlanId;
    private PaidBy defaultPaidBy;
    private Short sortOrder;
    private ActiveStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
