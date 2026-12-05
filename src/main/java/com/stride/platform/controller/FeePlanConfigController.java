package com.stride.platform.controller;

import com.stride.platform.dto.FeePlanCreateRequest;
import com.stride.platform.dto.FeePlanUpdateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.FeePlanConfigService;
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
 * Manages fee-plan definitions through the dashboard. The plan identifies a currency and
 * lifecycle state; its rate bands are maintained by {@link FeePlanTierConfigController}.
 */
@RestController
@RequestMapping("/config/fee-plans")
@RequiredArgsConstructor
public class FeePlanConfigController {

    private final FeePlanConfigService feePlanConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listFeePlans() {
        ResponseDto response = ResponseUtils.ok(feePlanConfigService.listAll());
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResponseDto> getById(@PathVariable Long id) {
        ResponseDto response = ResponseUtils.ok(feePlanConfigService.getById(id));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PostMapping
    public ResponseEntity<ResponseDto> create(@Valid @RequestBody FeePlanCreateRequest request) {
        ResponseDto response = ResponseUtils.ok(feePlanConfigService.create(request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto> update(@PathVariable Long id, @Valid @RequestBody FeePlanUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(feePlanConfigService.update(id, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
