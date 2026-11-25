package com.stride.shared.exception;

/**
 * Authentication is missing or invalid; mapped to HTTP 401 by the MVC exception handler.
 */
public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException(String message) {
        super(message);
    }

    public UnauthorizedException(String message, Throwable cause) {
        super(message, cause);
    }
}
