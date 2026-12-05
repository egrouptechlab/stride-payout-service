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
 * payout's own stored fields into a priced retry proposal, under a new system-generated
 * reference, and returns it — it does not create a payout. Payout only ever creates a payout for
 * a request Finance has already reserved and forwarded (see {@code README.md}: "Payout trusts the
 * payoutId and quoted charges on a create as Finance's own, which is why no other caller may
 * reach it"), so submitting this proposal to actually move money is a separate, later step
 * through that unchanged path. The failed payout's own row is never mutated by this call.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutRetryService {
    private static final int MAX_REFERENCE_LENGTH = 64;
    private static final String PREFIX = "RETRY-";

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
        return new PayoutRetryPreparedResponse(payout.getPublicId(), merchant.getOrganisationId(),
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
        request.setMerchantTransactionId(buildReference(payout.getMerchantTransactionReference()));
        request.setServiceCode(services.findById(payout.getMerchantServiceId()).orElseThrow().getServiceCode());
        request.setPayoutAccountIdentifier(
                accounts.findById(payout.getPayoutAccountId()).orElseThrow().getIdentifier());
        request.setMethod(payout.getMethod());
        request.setRecipientIdentifier(payout.getDestinationAccount());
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

    private String buildReference(String originalReference) {
        String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        int budget = MAX_REFERENCE_LENGTH - PREFIX.length() - 1 - shortId.length();
        String truncated = originalReference.length() > budget
                ? originalReference.substring(0, budget) : originalReference;
        return PREFIX + truncated + "-" + shortId;
    }
}
