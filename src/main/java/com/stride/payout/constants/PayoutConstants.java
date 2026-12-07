package com.stride.payout.constants;

import lombok.experimental.UtilityClass;

/**
 * Stable status values used when checking merchant and provider configuration. Keeping the value
 * here avoids divergent spellings across eligibility and synchronization paths.
 */
@UtilityClass
public class PayoutConstants {
    public static final String ACTIVE_STATUS = "ACTIVE";

    /** The system merchant's service every system payout (applyCharges false) is resolved against. */
    public static final String SYSTEM_SERVICE_CODE = "REVERSAL";
}
