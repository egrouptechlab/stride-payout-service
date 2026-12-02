package com.stride.payout.service;

import com.stride.payout.provider.spi.PayoutDestination;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Attempt and destination selected for one dispatch. On a concurrent replay, both values are
 * recovered from the committed winner so the losing request cannot submit through a new route.
 */
@Getter
@RequiredArgsConstructor
class PayoutDispatchPlan {
    private final PreparedPayout prepared;
    private final PayoutDestination destination;
}
