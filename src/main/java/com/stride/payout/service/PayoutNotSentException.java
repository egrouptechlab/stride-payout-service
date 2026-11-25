package com.stride.payout.service;

/**
 * A claimed payout failed before anything reached the provider, so its attempt may be released or
 * rescheduled. Failures after provider contact are never reported this way.
 */
public class PayoutNotSentException extends RuntimeException {
    public PayoutNotSentException(RuntimeException cause) {
        super("payout was not sent", cause);
    }

    @Override
    public RuntimeException getCause() {
        return (RuntimeException) super.getCause();
    }
}
