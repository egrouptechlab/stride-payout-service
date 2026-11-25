package com.stride.payout.service;

import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves the merchant from the caller's organisation claim and translates API input into the
 * same request handled for Collection messages. The service code is scoped to that merchant;
 * status reads also require ownership of the public payout ID.
 */
@Service
@RequiredArgsConstructor
public class PayoutRequestService {
    private final MerchantRepository merchants;
    private final MerchantServiceRepository services;
    private final PayoutRepository payouts;
    private final PayoutDispatchService dispatch;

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
        dispatch.accept(toEvent(merchant, service.getId(), request));
        Payout payout = payouts.findByMerchantIdAndMerchantTransactionReference(
                merchant.getId(), request.getMerchantTransactionId()).orElseThrow();
        return response(payout);
    }

    /**
     * Looks up a public payout ID under the merchant resolved from the organisation claim. A
     * missing row or a payout owned by another merchant produces the same not-found response.
     */
    public PayoutRequestResponse get(Long organisationId, UUID payoutId) {
        Merchant merchant = merchant(organisationId);
        Payout payout = payouts.findByPublicIdAndMerchantId(payoutId, merchant.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
        return response(payout);
    }

    private Merchant merchant(Long organisationId) {
        return merchants.findByOrganisationId(organisationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant not found"));
    }

    private PayoutRequestedEvent toEvent(Merchant merchant, Long serviceId, CreatePayoutRequest request) {
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setMerchantId(merchant.getId());
        event.setMerchantServiceId(serviceId);
        event.setPayoutAccountId(request.getPayoutAccountId());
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
