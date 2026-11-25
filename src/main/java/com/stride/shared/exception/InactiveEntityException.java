package com.stride.shared.exception;

/**
 * An operation requires an active entity; mapped to HTTP 409 when that requirement is not met.
 */
public class InactiveEntityException extends RuntimeException {
    public InactiveEntityException(String message) {
        super(message);
    }
}
