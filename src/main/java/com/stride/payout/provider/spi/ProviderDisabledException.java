package com.stride.payout.provider.spi;

/**
 * The selected provider is switched off. Nothing was sent: a new payout is not saved, and an
 * unsent attempt is released so the same request can be delivered again once it is enabled.
 */
public final class ProviderDisabledException extends RuntimeException {
    public ProviderDisabledException(String providerCode) {
        super("payout provider is disabled: " + providerCode);
    }
}
