package com.stride.payout.dto;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

/**
 * What Finance holds before forwarding a payout request. {@code totalDebit} is the amount Finance
 * reserves on the merchant balance; {@code recipientAmount} is what the recipient would receive.
 * Finance forwards the quoted charges on create, which prices the request again and, if the fee
 * plan changed in between, refuses it with 409 {@code CHARGES_CHANGED} instead of saving it at a
 * different price; a payout that is saved always carries the charges that were quoted.
 * {@code existingPayoutId} is set only when the merchant transaction ID already has a saved
 * payout, so Finance can recognize a replay instead of reserving a second time.
 */
@Getter
@Builder
public class PayoutQuoteResponse {
    private final Long organisationId;
    private final Long merchantId;
    private final Long merchantServiceId;
    private final Long payoutAccountId;
    private final BigDecimal amount;
    private final String currency;
    private final BigDecimal customerCharges;
    private final BigDecimal merchantCharges;
    private final BigDecimal recipientAmount;
    private final BigDecimal totalDebit;
    private final UUID existingPayoutId;
    /** For Finance's reports: the merchant's trading name, and the payout account's name (else its identifier). */
    private final String merchantName;
    private final String payoutAccountName;
}
