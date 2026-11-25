package com.stride.payout.finance;

/** Finance did not answer in time, so a hold may still be created after this call failed. */
public class FinanceHoldUncertainException extends RuntimeException {
    public FinanceHoldUncertainException(Throwable cause) {
        super("Finance hold outcome unknown", cause);
    }
}
