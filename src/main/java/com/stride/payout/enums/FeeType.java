package com.stride.payout.enums;

/**
 * Pricing rule for a fee plan amount band. FLAT_BANDS applies its fixed fee; PERCENT derives a
 * fee from the selected calculation base and then applies the tier's configured bounds.
 */
public enum FeeType {
    FLAT_BANDS,
    PERCENT
}
