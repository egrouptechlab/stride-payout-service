package com.stride.payout.provider.spi;

import com.stride.payout.enums.PayoutType;
import java.util.Optional;

/**
 * Submits one prepared payout to a payment provider. Implementations translate provider payloads
 * and responses but do not create payout rows, retry uncertain submissions, or publish final
 * results. A response must distinguish settlement, queue acceptance, rejection, and uncertainty.
 */
public interface PayoutProvider {
    /** The exact {@code payment_provider.code} this provider handles, such as {@code SAF_KE}; one provider per code. */
    String providerCode();

    /**
     * Returns the correlation reference for a provider whose reference is chosen by this service.
     * The coordinator saves it before dispatch, so a callback can be matched even when the call
     * times out. A provider that issues its own reference in the acknowledgement returns empty.
     */
    default Optional<String> generateReference(long payoutId, String sourceIdentifier) {
        return Optional.empty();
    }

    /**
     * True when nothing may be submitted: new payouts are refused and unsent attempts are held.
     * Callbacks and replays of already submitted payouts still work.
     */
    default boolean sendingDisabled() {
        return false;
    }

    /**
     * Per-payout-type variant of {@link #sendingDisabled()}, for a provider whose capabilities
     * (such as a reversal) can be switched on or off independently of its ordinary send. The
     * default delegates to the no-arg method, so a provider without such a distinction needs no
     * change.
     */
    default boolean sendingDisabled(PayoutType type) {
        return sendingDisabled();
    }

    /**
     * Returns the immediate submission outcome. Throw {@link PreDispatchException} only when the
     * request definitely was not sent and may be retried, or {@link ProviderValidationException}
     * only for a definite local validation failure before submission. All other exceptions are
     * treated as uncertain.
     */
    ProviderDispatchResult dispatch(PayoutProviderRequest command);
}
