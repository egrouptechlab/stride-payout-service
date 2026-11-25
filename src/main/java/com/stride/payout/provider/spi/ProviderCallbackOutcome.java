package com.stride.payout.provider.spi;

/**
 * ResultURL outcomes that can close a payout attempt. Success requires a matching disbursement
 * amount; failure records the provider code without treating an acknowledgement as settlement.
 */
public enum ProviderCallbackOutcome {
    SUCCESS, FAILURE
}
