package com.stride.payout.enums;

/**
 * Finance decides whether a B2C send is an ordinary payout, a refund, a reversal, or a platform payment; Payout only
 * carries the tag through.
 */
public enum PayoutType {
    PAYOUT,
    REFUND,
    REVERSAL,
    PLATFORM_PAYMENT
}
