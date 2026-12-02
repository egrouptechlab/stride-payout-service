package com.stride.payout.exception;

/**
 * An inbound message references unknown or disabled reference data. Listener policy sends
 * it directly to dead-letter; correct the reference data or payload before replaying.
 */
public class UnknownReferenceDataException extends RuntimeException {
    public UnknownReferenceDataException(String message) {
        super(message);
    }
}
