package com.stride.payout.constants;

import lombok.experimental.UtilityClass;

/**
 * Stable status values used when checking merchant and provider configuration. Keeping the value
 * here avoids divergent spellings across eligibility and synchronization paths.
 */
@UtilityClass
public class PayoutConstants {
    public static final String ACTIVE_STATUS = "ACTIVE";

    /** The system merchant's service a request with no merchant headers of type REVERSAL (or PAYOUT) resolves to. */
    public static final String SYSTEM_REVERSAL_SERVICE_CODE = "REVERSAL";
    /** The system merchant's service a request with no merchant headers of type REFUND resolves to. */
    public static final String SYSTEM_REFUND_SERVICE_CODE = "REFUND";
}
