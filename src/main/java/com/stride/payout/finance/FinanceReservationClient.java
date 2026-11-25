package com.stride.payout.finance;

/** Requires a committed Finance hold before any merchant provider submission. */
public interface FinanceReservationClient {
    void reserve(Long payoutId);
}
