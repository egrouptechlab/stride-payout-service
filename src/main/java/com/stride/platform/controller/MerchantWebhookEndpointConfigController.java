package com.stride.platform.controller;

import com.stride.platform.dto.MerchantWebhookEndpointCreateRequest;
import com.stride.platform.dto.MerchantWebhookEndpointUpdateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.MerchantWebhookEndpointConfigService;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manages merchant webhook destinations and their event groups through the dashboard. Delivery
 * is handled elsewhere; these routes only change the destination configuration.
 */
@RestController
@RequestMapping("/config/merchants/{merchantId}/webhook-endpoints")
@RequiredArgsConstructor
public class MerchantWebhookEndpointConfigController {

    private final MerchantWebhookEndpointConfigService merchantWebhookEndpointConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listMerchantWebhookEndpoints(@PathVariable Long merchantId) {
        ResponseDto response = ResponseUtils.ok(merchantWebhookEndpointConfigService.listByMerchant(merchantId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PostMapping
    public ResponseEntity<ResponseDto> create(@PathVariable Long merchantId,
                                               @Valid @RequestBody MerchantWebhookEndpointCreateRequest request) {
        ResponseDto response = ResponseUtils.ok(merchantWebhookEndpointConfigService.create(merchantId, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto> update(@PathVariable Long merchantId, @PathVariable Long id,
                                               @Valid @RequestBody MerchantWebhookEndpointUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(merchantWebhookEndpointConfigService.update(id, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
