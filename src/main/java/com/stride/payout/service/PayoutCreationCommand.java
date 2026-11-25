package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutRoute;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Inputs committed together when a new payout is created. The fingerprint and normalized
 * destination belong to the same request; the charge result is snapshotted before provider
 * contact so a retry cannot change the amount sent to the recipient.
 */
@Getter
@RequiredArgsConstructor
public class PayoutCreationCommand {
    private final PayoutRequestedEvent event;
    private final PayoutDestination destination;
    private final byte[] fingerprint;
    private final PayoutRoute route;
    private final ChargeCalculationResult chargeResult;
}
