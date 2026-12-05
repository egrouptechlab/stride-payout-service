package com.stride.platform.controller;

import com.stride.platform.service.MerchantConfigReadService;
import com.stride.shared.dto.ResponseDto;
import com.stride.shared.util.ResponseUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only dashboard API for a merchant's payout services: limits, approval threshold and status. */
@RestController
@RequestMapping("/config/merchants/{merchantId}/services")
@RequiredArgsConstructor
public class MerchantServiceConfigController {

    private final MerchantConfigReadService merchantConfigReadService;

    @GetMapping
    public ResponseEntity<ResponseDto> listMerchantServices(@PathVariable Long merchantId) {
        ResponseDto response = ResponseUtils.ok(merchantConfigReadService.listServices(merchantId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @GetMapping("/{serviceId}")
    public ResponseEntity<ResponseDto> getById(@PathVariable Long merchantId, @PathVariable Long serviceId) {
        ResponseDto response = ResponseUtils.ok(merchantConfigReadService.getService(merchantId, serviceId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
