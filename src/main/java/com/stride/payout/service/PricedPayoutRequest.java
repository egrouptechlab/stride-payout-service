package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutRoute;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Validated route, destination and price for one request. A replay has already passed its
 * fingerprint check against the stored payout.
 */
@Getter
@RequiredArgsConstructor
class PricedPayoutRequest {
    private final PayoutRequestedEvent event;
    private final PayoutReplay replay;
    private final PayoutDestination destination;
    private final byte[] fingerprint;
    private final PayoutRoute route;
    private final ChargeCalculationResult chargeResult;
}
