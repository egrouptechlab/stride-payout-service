package com.stride.platform.dto;

import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * A priced proposal for retrying a FAILED/NOT_SENT payout, built from its own stored fields under
 * a reference deterministically derived from the failed payout's own ID. Nothing has been
 * created, saved, or dispatched: {@code status} is always {@code PROPOSAL_ONLY} today, because
 * Payout only ever creates a payout for a request Finance has already reserved and forwarded, and
 * ops has no route to submit one either. Actually moving this money is a separate, later, manual
 * step: the merchant resubmits it themselves through the normal Finance-fronted flow.
 */
@Getter
@RequiredArgsConstructor
public class PayoutRetryPreparedResponse {
    private final String status;
    private final UUID originalPayoutId;
    private final Long organisationId;
    private final String merchantTransactionId;
    private final String serviceCode;
    private final String payoutAccountIdentifier;
    private final String method;
    private final String recipientIdentifier;
    private final String recipientName;
    private final BigDecimal amount;
    private final String currency;
    private final String reference;
    private final String bankCode;
    private final String accountReference;
    private final PayoutType type;
    private final BigDecimal quotedCustomerCharges;
    private final BigDecimal quotedMerchantCharges;
}
