package com.stride.payout.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** One payout source assigned to the merchant, joined with its account, currency and provider. */
@Getter
@RequiredArgsConstructor
public class MerchantPayoutAccountResponse {
    /** Payout's own ID for the account: what Finance's float account names as its owner. */
    private final Long payoutAccountId;
    private final String accountType;
    private final String identifier;
    private final String name;
    private final String currencyCode;
    private final String providerCode;
    private final String providerName;
    private final String accountStatus;
    private final String assignmentStatus;
}
