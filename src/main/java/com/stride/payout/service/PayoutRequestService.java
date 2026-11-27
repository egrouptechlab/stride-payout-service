package com.stride.payout.service;

import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves the merchant from the caller's organisation claim and translates API input into the
 * same request handled for Collection messages. The service code is scoped to that merchant.
 * Read-only lookups (get-by-id, list, per-payout detail) live in {@link PayoutLookupService}.
 */
@Service
@RequiredArgsConstructor
public class PayoutRequestService {
    private final MerchantRepository merchants;
    private final MerchantServiceRepository services;
    private final PayoutRepository payouts;
    private final PayoutDispatchService dispatch;
    private final MerchantPayoutAccountRepository assignments;
    private final PayoutAccountRepository accounts;

    @Value("${app.payout.merchant-creation.enabled:false}")
    private boolean merchantCreationEnabled;

    /**
     * Creates or replays a B2C request using the merchant transaction ID as its retry key.
     * The response reports current state, which may still be awaiting a provider callback.
     */
    public PayoutRequestResponse create(Long organisationId, CreatePayoutRequest request) {
        if (!merchantCreationEnabled) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "merchant payout creation is disabled");
        }
        String reference = request.getMerchantTransactionId();
        if (reference != null && reference.regionMatches(true, 0, "suspense_case:", 0, "suspense_case:".length())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reserved transaction reference");
        }
        Merchant merchant = merchant(organisationId);
        var service = services.findByMerchantIdAndServiceCode(merchant.getId(), request.getServiceCode())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown payout service"));
        Long payoutAccountId = payoutAccountId(merchant, request);
        dispatch.accept(toEvent(merchant, service.getId(), payoutAccountId, request));
        Payout payout = payouts.findByMerchantIdAndMerchantTransactionReference(
                merchant.getId(), request.getMerchantTransactionId()).orElseThrow();
        return response(payout);
    }

    private Merchant merchant(Long organisationId) {
        return merchants.findByOrganisationId(organisationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant not found"));
    }

    /**
     * Resolves {@code payoutAccountIdentifier} to the internal payout_account id, only ever from
     * the merchant's own assignments. An identifier shared by two assigned accounts on different
     * providers is never guessed. Assignment and status checks stay in
     * {@link PayoutEligibilityResolver}, so the event and its replay fingerprint are unchanged.
     */
    private Long payoutAccountId(Merchant merchant, CreatePayoutRequest request) {
        String identifier = request.getPayoutAccountIdentifier().strip();
        List<Long> assigned = assignments.findByMerchantId(merchant.getId()).stream()
                .map(MerchantPayoutAccount::getPayoutAccountId).distinct().toList();
        List<PayoutAccount> matches = assigned.isEmpty() ? List.of() : accounts.findAllById(assigned).stream()
                .filter(account -> identifier.equals(account.getIdentifier())).toList();
        if (matches.isEmpty()) {
            throw badRequest(PayoutEligibilityResolver.UNKNOWN_PAYOUT_ACCOUNT);
        }
        if (matches.size() > 1) {
            throw badRequest("payoutAccountIdentifier matches more than one payout account");
        }
        return matches.getFirst().getId();
    }

    private ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private PayoutRequestedEvent toEvent(Merchant merchant, Long serviceId, Long payoutAccountId,
            CreatePayoutRequest request) {
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setMerchantId(merchant.getId());
        event.setMerchantServiceId(serviceId);
        event.setPayoutAccountId(payoutAccountId);
        event.setOriginReference(request.getMerchantTransactionId());
        event.setMethod(request.getMethod());
        event.setRecipientIdentifier(request.getRecipientIdentifier());
        event.setRecipientName(request.getRecipientName());
        event.setAmount(request.getAmount());
        event.setCurrency(request.getCurrency());
        event.setReference(request.getReference());
        event.setBankCode(request.getBankCode());
        event.setAccountReference(request.getAccountReference());
        event.setChannel("API");
        return event;
    }

    private PayoutRequestResponse response(Payout payout) {
        return new PayoutRequestResponse(payout.getPublicId(), payout.getMerchantTransactionReference(), payout.getStatus());
    }
}
