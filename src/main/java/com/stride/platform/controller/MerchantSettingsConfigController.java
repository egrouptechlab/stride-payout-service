package com.stride.platform.controller;

import com.stride.platform.dto.MerchantSettingsUpdateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.MerchantSettingsConfigService;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes payout-owned merchant settings for dashboard configuration. Merchant identity fields
 * remain outside these updates; this API changes only the local code and industry MCC.
 */
@RestController
@RequestMapping("/v1/config/merchants")
@RequiredArgsConstructor
public class MerchantSettingsConfigController {

    private final MerchantSettingsConfigService merchantSettingsConfigService;

    @PatchMapping("/{merchantId}")
    public ResponseEntity<ResponseDto> updateSettings(@PathVariable Long merchantId,
                                                        @Valid @RequestBody MerchantSettingsUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(merchantSettingsConfigService.updateSettings(merchantId, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
