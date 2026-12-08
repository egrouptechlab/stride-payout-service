package com.stride.payout.messaging.publish;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import com.stride.payout.enums.PaidBy;
import lombok.Getter;
import lombok.Setter;
import lombok.Value;

/**
 * Terminal payout result for Finance to reconcile against the original funding decision. The
 * public payout ID and status form its deduplication key; a failure code records a definite
 * rejection, whether local validation or the provider produced it.
 */
@Getter
@Setter
public class FinancePayoutResult {
    private UUID payoutId;
    private Long merchantId;
    private Long organisationId;
    private Long payoutAccountId;
    private String originReference;
    private BigDecimal amount;
    private BigDecimal recipientAmount;
    private BigDecimal customerCharges;
    private BigDecimal merchantCharges;
    private BigDecimal totalDebit;
    private String currency;
    private PayoutStatus status;
    private PayoutType payoutType;
    private String providerTransactionId;
    private String failureCode;
    private List<Charge> charges;

    @Value
    public static class Charge {
        Long chargeTypeId;
        BigDecimal amount;
        PaidBy paidBy;
        String ledgerAccountCode;
        String payeeRef;
    }
}
