package com.stride.payout.enums;

/**
 * Finance decides whether a B2C send is an ordinary payout, a refund, or a reversal; Payout only
 * carries the tag through.
 */
public enum PayoutType {
    PAYOUT, REFUND, REVERSAL
}
