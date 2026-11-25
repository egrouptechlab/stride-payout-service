package com.stride.shared.exception;

/**
 * A requested record conflicts with an existing one; mapped to HTTP 409.
 */
public class DuplicateRecordException extends RuntimeException {
    public DuplicateRecordException(String message) {
        super(message);
    }
}
