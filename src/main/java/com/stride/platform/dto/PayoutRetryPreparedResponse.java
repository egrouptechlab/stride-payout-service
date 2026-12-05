package com.stride.platform.dto;

import com.stride.payout.enums.PayoutType;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * A priced proposal for retrying a FAILED/NOT_SENT payout, built from its own stored fields under
 * a new system-generated reference. Nothing has been created, saved, or dispatched: Payout only
 * ever creates a payout for a request Finance has already reserved and forwarded, so submitting
 * this proposal to actually move money is a separate step through that unchanged path.
 */
@Getter
@RequiredArgsConstructor
public class PayoutRetryPreparedResponse {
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
