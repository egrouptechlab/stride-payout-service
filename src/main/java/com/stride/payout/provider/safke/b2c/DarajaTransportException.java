package com.stride.payout.provider.safke.b2c;

/**
 * Transport failure after a B2C submission may have started. The dispatch service records an
 * uncertain attempt and leaves reconciliation to provider evidence instead of resending funds.
 */
public final class DarajaTransportException extends RuntimeException {
    public DarajaTransportException(Throwable cause) {
        super("Daraja transport outcome is unknown", cause);
    }
}
