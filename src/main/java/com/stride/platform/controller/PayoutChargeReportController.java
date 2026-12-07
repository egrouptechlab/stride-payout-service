package com.stride.platform.controller;

import com.stride.platform.dto.PayoutChargeReportFilterDto;
import com.stride.platform.service.PayoutChargeReportService;
import com.stride.shared.dto.ResponseDto;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ops-only cross-merchant payout charge report, authenticated the same way dashboard
 * configuration is (see {@code SecurityConfig.DASHBOARD_PATHS}) rather than through the merchant
 * proxy claim.
 */
@RestController
@RequestMapping("/ops/payouts/charges")
@RequiredArgsConstructor
public class PayoutChargeReportController {
    private final PayoutChargeReportService reports;

    @GetMapping
    public ResponseEntity<ResponseDto> list(@Valid PayoutChargeReportFilterDto filters) {
        ResponseDto response = ResponseUtils.ok(reports.list(filters));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
