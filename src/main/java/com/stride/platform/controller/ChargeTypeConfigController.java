package com.stride.platform.controller;

import com.stride.platform.dto.ChargeTypeCreateRequest;
import com.stride.platform.dto.ChargeTypeUpdateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.ChargeTypeConfigService;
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
 * Manages charge definitions used when configuring payout fees. A definition controls the
 * calculation defaults and ledger classification; its code stays stable after creation.
 */
@RestController
@RequestMapping("/config/charge-types")
@RequiredArgsConstructor
public class ChargeTypeConfigController {

    private final ChargeTypeConfigService chargeTypeConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listChargeTypes() {
        ResponseDto response = ResponseUtils.ok(chargeTypeConfigService.listAll());
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResponseDto> getById(@PathVariable Long id) {
        ResponseDto response = ResponseUtils.ok(chargeTypeConfigService.getById(id));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PostMapping
    public ResponseEntity<ResponseDto> create(@Valid @RequestBody ChargeTypeCreateRequest request) {
        ResponseDto response = ResponseUtils.ok(chargeTypeConfigService.create(request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto> update(@PathVariable Long id,
                                               @Valid @RequestBody ChargeTypeUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(chargeTypeConfigService.update(id, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
