package com.stride.payout.dto;

import com.stride.payout.enums.PayoutStatus;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Public response shared by payout creation and status reads. A successful creation response
 * reports the current processing state; only a later final status confirms settlement or failure.
 */
@Getter
@RequiredArgsConstructor
public class PayoutRequestResponse {
    private final UUID payoutId;
    private final String merchantTransactionId;
    private final PayoutStatus status;
}
