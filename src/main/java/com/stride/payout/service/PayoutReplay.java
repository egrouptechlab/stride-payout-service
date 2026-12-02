package com.stride.payout.service;

import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Stored payout, first attempt, and source account for a repeated origin reference. Replays use
 * this route even if the merchant's current eligibility changes after the original request.
 */
@Getter
@RequiredArgsConstructor
class PayoutReplay {
    private final Payout payout;
    private final PayoutAttempt attempt;
    private final PayoutAccount account;
}
