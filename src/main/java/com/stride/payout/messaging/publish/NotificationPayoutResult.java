package com.stride.payout.messaging.publish;

import com.stride.payout.enums.PayoutStatus;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/**
 * Terminal payout result for Notification. The normalized recipient identifier is included for
 * message delivery and must not be copied into routine diagnostic logs. The public payout ID and
 * status form the consumer deduplication key.
 */
@Getter
@Setter
public class NotificationPayoutResult {
    private UUID payoutId;
    private Long merchantId;
    private String originReference;
    private String recipientIdentifier;
    private String reference;
    private BigDecimal amount;
    private BigDecimal recipientAmount;
    private String currency;
    private PayoutStatus status;
    private String providerTransactionId;
}
