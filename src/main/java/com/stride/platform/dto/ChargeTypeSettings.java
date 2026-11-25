package com.stride.platform.dto;

import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.PaidBy;

/**
 * Holds the editable calculation and classification settings of a charge type. Create and update
 * requests share these fields so they apply the same validation rules.
 */
public interface ChargeTypeSettings {
    String getName();

    ChargeCategory getCategory();

    String getLedgerAccountCode();

    CalculationBase getCalculationBase();

    Long getBaseChargeTypeId();

    boolean isMandatory();

    Long getDefaultFeePlanId();

    PaidBy getDefaultPaidBy();

    Short getSortOrder();
}
