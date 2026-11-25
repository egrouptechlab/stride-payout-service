package com.stride.payout.messaging.publish;

import com.stride.payout.enums.PayoutStatus;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/**
 * Final result returned to Collection only for a system-origin suspense refund. The origin
 * reference identifies the suspense case so Collection can reconcile a successful or failed
 * payout without receiving general merchant API payout results.
 */
@Getter
@Setter
public class CollectionPayoutResult {
    private UUID payoutId;
    private String originReference;
    private PayoutStatus status;
    private String providerTransactionId;
    private String failureCode;
}
