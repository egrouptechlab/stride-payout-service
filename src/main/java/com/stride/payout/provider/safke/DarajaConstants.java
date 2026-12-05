package com.stride.payout.provider.safke;

import lombok.experimental.UtilityClass;

/**
 * Daraja protocol values shared across the B2C and reversal request/callback paths, centralized so
 * the currency restriction and the success result code can't drift between the two.
 */
@UtilityClass
public class DarajaConstants {
    public static final String CURRENCY = "KES";
    public static final String SUCCESS_RESULT_CODE = "0";
}
