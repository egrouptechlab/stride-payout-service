package com.stride.platform.dto;

import com.stride.payout.enums.ActiveStatus;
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
 * Updates the editable settings of an existing charge definition. The code is supplied at
 * creation and cannot be changed through this request.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ChargeTypeUpdateRequest implements ChargeTypeSettings {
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
    @NotNull
    private ActiveStatus status;
}
