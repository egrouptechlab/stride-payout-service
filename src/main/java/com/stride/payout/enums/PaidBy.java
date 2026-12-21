package com.stride.payout.enums;

/**
 * Party charged for a payout fee. Customer-paid fees reduce the provider disbursement; merchant
 * fees remain separate and are included in the total debit reported to Finance.
 */
public enum PaidBy {
    CUSTOMER,
    MERCHANT
}
