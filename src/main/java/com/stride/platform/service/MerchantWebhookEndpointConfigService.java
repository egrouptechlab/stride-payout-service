package com.stride.platform.service;

import com.stride.payout.enums.ActiveStatus;
import com.stride.platform.mapper.MerchantWebhookEndpointMapper;
import com.stride.platform.dto.MerchantWebhookEndpointCreateRequest;
import com.stride.platform.dto.MerchantWebhookEndpointDto;
import com.stride.platform.dto.MerchantWebhookEndpointUpdateRequest;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.MerchantWebhookEndpoint;
import com.stride.payout.repository.MerchantWebhookEndpointRepository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages merchant webhook destinations grouped by event type. Stores references to signing secrets,
 * not secret material, and does not send notifications or reschedule retained webhook rows.
 */
@Service
@RequiredArgsConstructor
public class MerchantWebhookEndpointConfigService {
    private static final String DUPLICATE_ENDPOINT_MESSAGE_TEMPLATE = "Merchant %s already has a webhook endpoint for event group %s";
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No webhook endpoint with id ";

    private final MerchantWebhookEndpointRepository merchantWebhookEndpointRepository;
    private final MerchantWebhookEndpointMapper merchantWebhookEndpointMapper;

    @Transactional(readOnly = true)
    public List<MerchantWebhookEndpointDto> listByMerchant(Long merchantId) {
        return merchantWebhookEndpointMapper.toDtoList(merchantWebhookEndpointRepository.findByMerchantId(merchantId));
    }

    /**
     * Registers an active destination for a merchant/event-group pair.
     *
     * @throws DuplicateRecordException if that merchant already has an endpoint for the event group
     */
    @Transactional
    public MerchantWebhookEndpointDto create(Long merchantId, MerchantWebhookEndpointCreateRequest request) {
        boolean duplicate = merchantWebhookEndpointRepository
                .findByMerchantIdAndEventGroup(merchantId, request.getEventGroup())
                .isPresent();
        if (duplicate) {
            throw new DuplicateRecordException(
                    DUPLICATE_ENDPOINT_MESSAGE_TEMPLATE.formatted(merchantId, request.getEventGroup()));
        }

        MerchantWebhookEndpoint endpoint = new MerchantWebhookEndpoint();
        endpoint.setMerchantId(merchantId);
        endpoint.setEventGroup(request.getEventGroup());
        endpoint.setUrl(request.getUrl());
        endpoint.setSigningSecretRef(request.getSigningSecretRef());
        endpoint.setStatus(ActiveStatus.ACTIVE);
        endpoint.setStatusDescription(endpoint.getStatus().description());

        return merchantWebhookEndpointMapper.toDto(merchantWebhookEndpointRepository.save(endpoint));
    }

    /**
     * Replaces the endpoint URL, signing-secret reference, and status while retaining its merchant
     * and event group. The caller must enforce any merchant ownership restriction.
     *
     * @throws MissingRecordException if the endpoint does not exist
     */
    @Transactional
    public MerchantWebhookEndpointDto update(Long id, MerchantWebhookEndpointUpdateRequest request) {
        MerchantWebhookEndpoint endpoint = merchantWebhookEndpointRepository.findById(id)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + id));
        endpoint.setUrl(request.getUrl());
        endpoint.setSigningSecretRef(request.getSigningSecretRef());
        endpoint.setStatus(request.getStatus());
        endpoint.setStatusDescription(endpoint.getStatus().description());

        return merchantWebhookEndpointMapper.toDto(merchantWebhookEndpointRepository.save(endpoint));
    }
}
