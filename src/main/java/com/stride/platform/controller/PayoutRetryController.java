package com.stride.platform.controller;

import com.stride.platform.service.PayoutRetryService;
import com.stride.shared.dto.ResponseDto;
import com.stride.shared.util.ResponseUtils;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ops-only recovery for a payout dispatch has permanently given up on, authenticated the same way
 * dashboard configuration is (see {@code SecurityConfig.DASHBOARD_PATHS}) rather than through the
 * merchant proxy claim. Named {@code retry-proposal}, not {@code retry}: this prepares and prices
 * a proposal only, since ops has no route of its own to actually submit one.
 */
@RestController
@RequestMapping("/ops/payouts")
@RequiredArgsConstructor
public class PayoutRetryController {
    private final PayoutRetryService retryService;

    @PostMapping("/{publicId}/retry-proposal")
    public ResponseEntity<ResponseDto> retry(@PathVariable UUID publicId) {
        ResponseDto response = ResponseUtils.ok(retryService.retry(publicId));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
