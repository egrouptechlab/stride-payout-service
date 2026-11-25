package com.stride.payout.advice;

import com.stride.payout.controller.PayoutRequestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps merchant payout request validation failures to HTTP 400 responses. Its scope is the
 * merchant controller; provider callback failures retain their own delivery behavior.
 */
@RestControllerAdvice(assignableTypes = PayoutRequestController.class)
public class PayoutRequestExceptionHandler {
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail invalidRequest(IllegalArgumentException error) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setDetail(error.getMessage());
        return problem;
    }
}
