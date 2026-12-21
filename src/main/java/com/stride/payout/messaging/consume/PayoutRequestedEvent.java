package com.stride.payout.messaging.consume;

import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Internal representation of a merchant's payout request, built by {@code PayoutRequestService}
 * from the merchant API's {@code CreatePayoutRequest}. {@code originReference} is unique for that
 * merchant and used to reject conflicting redeliveries. {@code payoutId} and the quoted charges
 * are plain nullable fields: {@code POST /payout} is the only caller that builds this event, and
 * it enforces their presence itself before dispatch sees it.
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
    private UUID payoutId;
    private BigDecimal quotedCustomerCharges;
    private BigDecimal quotedMerchantCharges;
    private String channel = "SYSTEM";
    private PayoutType type = PayoutType.PAYOUT;
    /** {@code false} is Finance asking for no system charges (every charge type except the provider category). */
    private boolean applySystemCharges = true;
    /** {@code false} is Finance asking for no provider tariff line. */
    private boolean applyProviderCharges = true;

    @Override
    public String toString() {
        return "PayoutRequestedEvent[merchantId=" + merchantId + ", originReference=" + originReference
                + ", recipient=redacted]";
    }
}
