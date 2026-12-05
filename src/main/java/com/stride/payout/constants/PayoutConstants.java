package com.stride.payout.constants;

import lombok.experimental.UtilityClass;

/**
 * Stable status values used when checking merchant and provider configuration. Keeping the value
 * here avoids divergent spellings across eligibility and synchronization paths.
 */
@UtilityClass
public class PayoutConstants {
    public static final String ACTIVE_STATUS = "ACTIVE";

    /** Reserved {@code merchantTransactionId} prefix for system-issued suspense refunds. */
    public static final String SUSPENSE_CASE_PREFIX = "suspense_case:";
}
