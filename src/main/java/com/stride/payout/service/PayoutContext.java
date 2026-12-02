package com.stride.payout.service;

import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.PaymentProvider;
import com.stride.payout.model.PayoutAccount;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Related configuration loaded for a new request. Eligibility checks these rows together so a
 * merchant cannot dispatch through an inactive service, unassigned source, or inactive provider.
 */
@Getter
@RequiredArgsConstructor
class PayoutContext {
    private final Merchant merchant;
    private final MerchantService service;
    private final MerchantPayoutAccount assignment;
    private final PayoutAccount account;
    private final PaymentProvider provider;
}
