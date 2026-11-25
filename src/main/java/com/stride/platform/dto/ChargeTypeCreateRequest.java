package com.stride.platform.dto;

import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.PaidBy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Defines a charge's stable code, ledger classification and calculation defaults.
 * The service validates dependencies between base charge, mandatory flag and default fee plan.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ChargeTypeCreateRequest implements ChargeTypeSettings {
    @NotBlank
    private String code;
    @NotBlank
    private String name;
    @NotNull
    private ChargeCategory category;
    @NotBlank
    private String ledgerAccountCode;
    @NotNull
    private CalculationBase calculationBase;
    private Long baseChargeTypeId;
    private boolean mandatory;
    private Long defaultFeePlanId;
    @NotNull
    private PaidBy defaultPaidBy;
    @NotNull
    private Short sortOrder;
}
