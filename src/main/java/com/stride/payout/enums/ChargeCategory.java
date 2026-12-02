package com.stride.payout.enums;

/**
 * Accounting category attached to a charge type. It distinguishes PSP revenue from regulator
 * pass-throughs and partner payables in the charge catalog; payout charge rows retain the type ID.
 */
public enum ChargeCategory {
    REVENUE, PASS_THROUGH, PAYABLE
}
