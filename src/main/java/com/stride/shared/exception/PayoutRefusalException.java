package com.stride.shared.exception;

import com.stride.shared.dto.ErrorCode;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ResponseStatusException;

/**
 * A payout refusal with a stable {@link ErrorCode} the caller can branch on, instead of parsing the
 * message. Caught by {@link ResponseStatusException}-handling code exactly like any other, but answered
 * with {@code errorCode} set in the envelope.
 */
public class PayoutRefusalException extends ResponseStatusException {
    private final ErrorCode errorCode;

    public PayoutRefusalException(HttpStatusCode status, String reason, ErrorCode errorCode) {
        super(status, reason);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
