package com.stride.platform.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.service.PayoutRequestService;
import com.stride.platform.dto.PayoutRetryPreparedResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ops-triggered recovery for a payout dispatch has permanently given up on. Rebuilds the failed
 * payout's own stored fields into a priced retry proposal, under a reference deterministically
 * derived from the failed payout's own ID, and returns it — it does not create a payout. Payout
 * only ever creates a payout for a request Finance has already reserved and forwarded (see
 * {@code README.md}: "Payout trusts the payoutId and quoted charges on a create as Finance's own,
 * which is why no other caller may reach it"), and ops itself has no route to Finance's merchant
 * payout path either (ops may only call Finance's float-funding hold). Actually moving this money
 * today requires the merchant to resubmit it themselves through the normal Finance-fronted flow;
 * this response is what that resubmission should carry. The failed payout's own row is never
 * mutated by this call, and calling it again for the same payout returns the identical proposal.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutRetryService {
    private static final String PREFIX = "RETRY-";
    static final String PROPOSAL_ONLY_STATUS = "PROPOSAL_ONLY";
    private static final String TRANSACTION_DESTINATION = "TRANSACTION";

    private final PayoutRepository payouts;
    private final MerchantRepository merchants;
    private final MerchantServiceRepository services;
    private final PayoutAccountRepository accounts;
    private final BankRepository banks;
    private final PayoutRequestService requests;

    public PayoutRetryPreparedResponse retry(UUID publicId) {
        Payout payout = payouts.findByPublicId(publicId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
        requireRetriable(payout);
        Merchant merchant = merchants.findById(payout.getMerchantId()).orElseThrow();
        CreatePayoutRequest request = buildRetryRequest(payout);
        ChargeCalculationResult charges = requests.quoteForMerchant(merchant, request);
        log.info("[Payout][OpsRetry] Prepared a retry proposal for a FAILED/NOT_SENT payout; nothing has "
                + "been created or submitted yet. originalPayoutId={}, preparedMerchantTransactionId={}",
                payout.getPublicId(), request.getMerchantTransactionId());
        return new PayoutRetryPreparedResponse(PROPOSAL_ONLY_STATUS, payout.getPublicId(), merchant.getOrganisationId(),
                request.getMerchantTransactionId(), request.getServiceCode(), request.getPayoutAccountIdentifier(),
                request.getMethod(), request.getRecipientIdentifier(), request.getRecipientName(),
                request.getAmount(), request.getCurrency(), request.getReference(), request.getBankCode(),
                request.getAccountReference(), request.getType(),
                charges.getCustomerCharges(), charges.getMerchantCharges());
    }

    private void requireRetriable(Payout payout) {
        if (payout.getStatus() != PayoutStatus.FAILED || !"NOT_SENT".equals(payout.getResultCode())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "only a payout FAILED with NOT_SENT may be retried");
        }
        if (payout.getMethod() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "payout predates the stored delivery method and cannot be retried automatically");
        }
    }

    private CreatePayoutRequest buildRetryRequest(Payout payout) {
        CreatePayoutRequest request = new CreatePayoutRequest();
        request.setMerchantTransactionId(buildReference(payout.getPublicId()));
        request.setServiceCode(services.findById(payout.getMerchantServiceId()).orElseThrow().getServiceCode());
        request.setPayoutAccountIdentifier(
                accounts.findById(payout.getPayoutAccountId()).orElseThrow().getIdentifier());
        request.setMethod(payout.getMethod());
        // A reversal sent to its original transaction stores that transaction, not a number, as its
        // destination; its proposal goes back without a recipient, as Finance first sent it.
        if (!TRANSACTION_DESTINATION.equals(payout.getDestinationType())) {
            request.setRecipientIdentifier(payout.getDestinationAccount());
        }
        request.setRecipientName(payout.getRecipientName());
        request.setAmount(payout.getAmount());
        request.setCurrency(payout.getCurrency());
        request.setReference(payout.getDescription());
        if (payout.getBankId() != null) {
            request.setBankCode(banks.findById(payout.getBankId()).orElseThrow().getBankCode());
        }
        request.setAccountReference(payout.getDestinationReference());
        request.setType(payout.getPayoutType());
        return request;
    }

    /**
     * Deterministic, not random: retrying the same payout twice must return the same proposal, so
     * that two prepared proposals for one failed payout are never both submittable as if they were
     * different payments. 6 + 32 = 38 characters, always well under the 64-character column limit.
     */
    private String buildReference(UUID originalPayoutId) {
        return PREFIX + originalPayoutId.toString().replace("-", "");
    }
}
