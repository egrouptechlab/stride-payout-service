package com.stride.shared.exception;

/**
 * A required record was not found; mapped to HTTP 404 with an {@code ErrorResponseDto}.
 */
public class MissingRecordException extends RuntimeException {
    public MissingRecordException(String message) {
        super(message);
    }
}
