package com.stride.platform.controller;

import com.stride.platform.dto.FeePlanTierRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.FeePlanTierConfigService;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manages the amount bands that determine a fee plan's rate. Tier changes are scoped to the
 * selected plan; the plan's name, currency, and lifecycle are managed separately.
 */
@RestController
@RequestMapping("/config/fee-plans/{feePlanId}/tiers")
@RequiredArgsConstructor
public class FeePlanTierConfigController {

    private final FeePlanTierConfigService feePlanTierConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listFeePlanTiers(@PathVariable Long feePlanId) {
        ResponseDto response = ResponseUtils.ok(feePlanTierConfigService.listByFeePlan(feePlanId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PostMapping
    public ResponseEntity<ResponseDto> create(@PathVariable Long feePlanId,
                                               @Valid @RequestBody FeePlanTierRequest request) {
        ResponseDto response = ResponseUtils.ok(feePlanTierConfigService.create(feePlanId, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{tierId}")
    public ResponseEntity<ResponseDto> update(@PathVariable Long feePlanId, @PathVariable Long tierId,
                                               @Valid @RequestBody FeePlanTierRequest request) {
        ResponseDto response = ResponseUtils.ok(feePlanTierConfigService.update(tierId, request));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @DeleteMapping("/{tierId}")
    public ResponseEntity<Void> delete(@PathVariable Long feePlanId, @PathVariable Long tierId) {
        feePlanTierConfigService.delete(tierId);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
