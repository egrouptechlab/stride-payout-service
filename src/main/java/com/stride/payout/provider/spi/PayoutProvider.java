package com.stride.payout.provider.spi;

/**
 * Submits one prepared payout to a payment provider. Implementations translate provider payloads
 * and responses but do not create payout rows, retry uncertain submissions, or publish final
 * results. A response must distinguish settlement, queue acceptance, rejection, and uncertainty.
 */
public interface PayoutProvider {
    String code();

    /**
     * Returns the immediate submission outcome. Throw {@link PreDispatchException} only when the
     * request definitely was not sent; the coordinator may release that attempt for redelivery.
     */
    ProviderDispatchResult dispatch(PayoutProviderRequest command);
}
