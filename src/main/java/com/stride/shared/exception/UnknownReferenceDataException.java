package com.stride.shared.exception;

/**
 * An Identity merchant sync references unknown or disabled country/currency data; mapped to
 * HTTP 422 with an {@code ErrorResponseDto}.
 */
public class UnknownReferenceDataException extends RuntimeException {
    public UnknownReferenceDataException(String message) {
        super(message);
    }
}
