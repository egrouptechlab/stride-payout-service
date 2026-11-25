package com.stride.payout.messaging.consume;

import java.math.BigDecimal;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Approved payout request from Collection. Collection supplies the merchant, service, and source
 * account IDs after its funding decision; {@code originReference} is unique for that merchant and
 * used to reject conflicting redeliveries. The merchant API creates the same shape with channel
 * {@code API}, while messages that omit channel default to {@code SYSTEM}.
 */
@Data
@NoArgsConstructor
public class PayoutRequestedEvent {
    private Long merchantId;
    private Long merchantServiceId;
    private Long payoutAccountId;
    private String originReference;
    private String method;
    private String recipientIdentifier;
    private String recipientName;
    private BigDecimal amount;
    private String currency;
    private String reference;
    private String bankCode;
    private String accountReference;
    private String channel = "SYSTEM";

    @Override public String toString() {
        return "PayoutRequestedEvent[merchantId=" + merchantId + ", originReference=" + originReference
                + ", recipient=redacted]";
    }
}
