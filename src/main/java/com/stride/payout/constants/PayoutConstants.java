package com.stride.payout.constants;

/**
 * Stable status values used when checking merchant and provider configuration. Keeping the value
 * here avoids divergent spellings across eligibility and synchronization paths.
 */
public final class PayoutConstants {
    public static final String ACTIVE_STATUS = "ACTIVE";

    private PayoutConstants() {
    }
}
