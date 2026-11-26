package com.stride.platform.controller;

import com.stride.platform.service.PayoutReconciliationService;
import com.stride.shared.dto.ResponseDto;
import com.stride.shared.util.ResponseUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ops-only payout reconciliation routes, authenticated the same way dashboard configuration is
 * (see {@code SecurityConfig.DASHBOARD_PATHS}) rather than through the merchant proxy claim.
 */
@RestController
@RequestMapping("/v1/ops/payouts")
@RequiredArgsConstructor
public class PayoutReconciliationController {
    private final PayoutReconciliationService reconciliation;

    @GetMapping("/unknown")
    public ResponseEntity<ResponseDto> unknown(@RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        ResponseDto response = ResponseUtils.ok(reconciliation.unknownPayouts(page, size));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
