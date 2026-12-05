package com.stride.payout.advice;

import lombok.extern.slf4j.Slf4j;
import com.stride.payout.controller.PayoutRequestController;
import com.stride.payout.exception.PayoutRequestConflictException;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.platform.controller.PayoutRetryController;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps merchant payout request validation failures to HTTP 400, and a disabled provider to 503.
 * Its scope is the merchant controller and the ops retry controller, both of which run requests
 * through the same create/quote pipeline; provider callback failures retain their own delivery
 * behavior.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {PayoutRequestController.class, PayoutRetryController.class})
@Slf4j
public class PayoutRequestExceptionHandler {
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail invalidRequest(IllegalArgumentException error) {
        log.warn("[PayoutApi][BadRequest] Merchant request refused with 400. reason={}",
                error.getMessage());
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setDetail(error.getMessage());
        return problem;
    }

    @ExceptionHandler(ProviderDisabledException.class)
    public ProblemDetail providerDisabled(ProviderDisabledException error) {
        log.warn("[PayoutApi][Unavailable] Merchant request answered 503; the caller should retry later with "
                + "the same merchantTransactionId. reason={}",
                error.getMessage());
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
        problem.setDetail("payout provider is temporarily unavailable; retry later with the same merchantTransactionId");
        return problem;
    }

    /**
     * A new payout's charges drifted from the quote, or a replay's stored payout does not match
     * the payout ID the caller expects to reuse. Nothing was saved; the caller should re-quote
     * (charges) or investigate (payout ID) before retrying.
     */
    @ExceptionHandler(PayoutRequestConflictException.class)
    public ProblemDetail requestConflict(PayoutRequestConflictException error) {
        log.warn("[PayoutApi][Conflict] Merchant request refused with 409; nothing was saved. code={}",
                error.getCode());
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setProperty("code", error.getCode());
        return problem;
    }
}
