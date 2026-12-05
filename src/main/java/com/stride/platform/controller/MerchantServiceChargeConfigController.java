package com.stride.platform.controller;

import com.stride.platform.dto.MerchantServiceChargeCreateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.MerchantServiceChargeConfigService;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Creates merchant service charge assignments with effective dates and lists active assignments.
 * The date range determines which configured charge applies when a payout is priced.
 */
@RestController
@RequestMapping("/config/merchant-services/{merchantServiceId}/charges")
@RequiredArgsConstructor
public class MerchantServiceChargeConfigController {

    private final MerchantServiceChargeConfigService merchantServiceChargeConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listCurrentlyEffectiveCharges(@PathVariable Long merchantServiceId) {
        ResponseDto response = ResponseUtils.ok(merchantServiceChargeConfigService.listCurrentlyEffective(merchantServiceId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PostMapping
    public ResponseEntity<ResponseDto> create(@PathVariable Long merchantServiceId,
                                               @Valid @RequestBody MerchantServiceChargeCreateRequest request) {
        ResponseDto response = ResponseUtils.ok(merchantServiceChargeConfigService.create(merchantServiceId, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
