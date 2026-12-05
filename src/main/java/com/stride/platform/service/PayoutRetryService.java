package com.stride.platform.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.service.PayoutRequestService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ops-triggered recovery for a payout dispatch has permanently given up on. Rebuilds the failed
 * payout's own stored fields into a brand-new payout, under a new system-generated reference, run
 * through the exact same quote-then-create pipeline a merchant-initiated {@code POST /payout}
 * uses - never a replay, and never a mutation of the original row.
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

    public PayoutRequestResponse retry(UUID publicId) {
        Payout payout = payouts.findByPublicId(publicId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
        requireRetriable(payout);
        Merchant merchant = merchants.findById(payout.getMerchantId()).orElseThrow();
        CreatePayoutRequest request = buildRetryRequest(payout);
        ChargeCalculationResult charges = requests.quoteForMerchant(merchant, request);
        request.setQuotedCustomerCharges(charges.getCustomerCharges());
        request.setQuotedMerchantCharges(charges.getMerchantCharges());
        PayoutRequestResponse response = requests.createForMerchant(merchant, request);
        log.info("[Payout][OpsRetry] Retried a FAILED/NOT_SENT payout as a new one. "
                + "originalPayoutId={}, newPayoutId={}, newMerchantTransactionId={}",
                payout.getPublicId(), response.getPayoutId(), response.getMerchantTransactionId());
        return response;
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
