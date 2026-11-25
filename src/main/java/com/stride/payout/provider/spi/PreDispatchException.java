package com.stride.payout.provider.spi;

/**
 * Signals a failure known to have happened before provider contact, such as OAuth failure. The
 * coordinator may return the attempt to PREPARED for redelivery; transport errors after a payout
 * request starts must instead produce an uncertain result.
 */
public final class PreDispatchException extends RuntimeException {
    public PreDispatchException(Throwable cause) {
        super("provider unavailable before payout submission", cause);
    }
}
