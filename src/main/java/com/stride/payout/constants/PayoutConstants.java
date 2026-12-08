package com.stride.payout.constants;

import lombok.experimental.UtilityClass;

/**
 * Stable status values used when checking merchant and provider configuration. Keeping the value
 * here avoids divergent spellings across eligibility and synchronization paths.
 */
@UtilityClass
public class PayoutConstants {
    public static final String ACTIVE_STATUS = "ACTIVE";
    public static final String B2C_SHORTCODE_ACCOUNT_TYPE = "B2C_SHORTCODE";

    /** The system merchant's service a request with no merchant headers of type REVERSAL (or PAYOUT) resolves to. */
    public static final String SYSTEM_REVERSAL_SERVICE_CODE = "REVERSAL";
    /** The system merchant's service a request with no merchant headers of type REFUND resolves to. */
    public static final String SYSTEM_REFUND_SERVICE_CODE = "REFUND";
    /** The system merchant's service a request with no merchant headers of type PLATFORM_PAYMENT resolves to. */
    public static final String SYSTEM_PLATFORM_PAYMENT_SERVICE_CODE = "PLATFORM_PAYMENT";
}
