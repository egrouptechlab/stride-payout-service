package com.stride.shared.dto;

/**
 * Stable, machine-readable merchant API errors. Add codes as their corresponding flows
 * are implemented; existing values are part of the integration contract.
 */
public enum ErrorCode {
    VALIDATION_FAILED,
    UNAUTHORIZED,
    FORBIDDEN,
    DUPLICATE_TRANSACTION_ID,
    MERCHANT_INACTIVE,
    SERVICE_INACTIVE,
    AMOUNT_OUT_OF_RANGE,
    NO_PUSH_ROUTE,
    UNKNOWN_PAYOUT_SERVICE,
    UNKNOWN_PAYOUT_ACCOUNT
}
