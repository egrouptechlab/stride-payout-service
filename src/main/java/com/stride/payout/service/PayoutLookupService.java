package com.stride.payout.service;

import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only merchant-facing payout lookups. Ownership is always the caller's own merchant,
 * resolved from claims the same way {@link PayoutRequestService#create} does - never accepted
 * from a filter or path value. A payout belonging to a different merchant is indistinguishable
 * from a missing one.
 */
@Service
@RequiredArgsConstructor
public class PayoutLookupService {
    private final MerchantRepository merchants;
    private final PayoutRepository payouts;

    /**
     * Looks up a public payout ID under the merchant resolved from the organisation claim. A
     * missing row or a payout owned by another merchant produces the same not-found response.
     */
    public PayoutSummaryResponse get(Long organisationId, UUID payoutId) {
        return summary(ownedPayout(organisationId, payoutId));
    }

    /**
     * Resolves the merchant from the organisation claim and loads the payout, throwing the same
     * 404 whether the payout is missing or owned by a different merchant. Shared by every
     * merchant-facing per-payout read (attempts, charges, callbacks) so each gets one ownership
     * check, not a duplicated one.
     */
    Payout ownedPayout(Long organisationId, UUID payoutId) {
        Merchant merchant = merchant(organisationId);
        return payouts.findByPublicIdAndMerchantId(payoutId, merchant.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
    }

    private Merchant merchant(Long organisationId) {
        return merchants.findByOrganisationId(organisationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant not found"));
    }

    private PayoutSummaryResponse summary(Payout payout) {
        return new PayoutSummaryResponse(payout.getPublicId(), payout.getMerchantTransactionReference(),
                payout.getStatus(), payout.getStatusDescription(), payout.getDestinationType(),
                payout.getDestinationAccount(), payout.getPayoutAccountId(), payout.getMerchantServiceId(),
                payout.getAmount(), payout.getCurrency(), payout.getCustomerCharges(), payout.getMerchantCharges(),
                payout.getSubmittedAt(), payout.getCompletedAt());
    }
}
