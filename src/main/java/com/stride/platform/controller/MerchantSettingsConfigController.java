package com.stride.platform.controller;

import com.stride.platform.dto.MerchantFilterDto;
import com.stride.platform.dto.MerchantSettingsUpdateRequest;
import com.stride.platform.service.MerchantConfigReadService;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.MerchantSettingsConfigService;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes payout-owned merchant settings for dashboard configuration. Merchant identity fields
 * remain outside these updates; this API changes only the local code and industry MCC. The reads
 * list and fetch every merchant (dashboard admin), with the country name joined in.
 */
@RestController
@RequestMapping("/config/merchants")
@RequiredArgsConstructor
public class MerchantSettingsConfigController {

    private final MerchantSettingsConfigService merchantSettingsConfigService;
    private final MerchantConfigReadService merchantConfigReadService;

    @GetMapping
    public ResponseEntity<ResponseDto> listMerchants(@Valid @ModelAttribute MerchantFilterDto filters) {
        ResponseDto response = ResponseUtils.ok(merchantConfigReadService.listMerchants(filters));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @GetMapping("/{merchantId}")
    public ResponseEntity<ResponseDto> getById(@PathVariable Long merchantId) {
        ResponseDto response = ResponseUtils.ok(merchantConfigReadService.getMerchant(merchantId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{merchantId}")
    public ResponseEntity<ResponseDto> updateSettings(@PathVariable Long merchantId,
                                                        @Valid @RequestBody MerchantSettingsUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(merchantSettingsConfigService.updateSettings(merchantId, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
