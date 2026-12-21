package com.stride.payout.enums;

/**
 * Selects the value a fee plan tier applies to. AMOUNT uses the original payout amount; CHARGE
 * uses the already resolved charge identified by base_charge_type_id.
 */
public enum CalculationBase {
    AMOUNT,
    CHARGE
}
