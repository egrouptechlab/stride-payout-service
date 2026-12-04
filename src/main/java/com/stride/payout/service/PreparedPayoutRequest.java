package com.stride.payout.service;

import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Merchant, service and payout account resolved from the caller's claim and request. */
@Getter
@RequiredArgsConstructor
class PreparedPayoutRequest {
    private final Merchant merchant;
    private final MerchantService service;
    private final Long payoutAccountId;
}
