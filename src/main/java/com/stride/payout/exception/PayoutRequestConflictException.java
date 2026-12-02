package com.stride.payout.exception;

import lombok.Getter;

/**
 * A new payout's resolved charges no longer match the quote the caller priced it against, or a
 * replayed request's stored payout does not belong to the payout ID the caller now expects to
 * reuse. Nothing is saved before this is thrown.
 */
@Getter
public class PayoutRequestConflictException extends RuntimeException {
    private final String code;

    public PayoutRequestConflictException(String code) {
        super(code);
        this.code = code;
    }
}
