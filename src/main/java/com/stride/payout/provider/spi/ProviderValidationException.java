package com.stride.payout.provider.spi;

/** A provider adapter rejected the request before attempting to submit it. */
public final class ProviderValidationException extends IllegalArgumentException {
    public ProviderValidationException(IllegalArgumentException cause) {
        super("provider request failed local validation", cause);
    }
}
