package com.stride.platform.controller;

import com.stride.platform.dto.PayoutDashboardFilterDto;
import com.stride.platform.service.PayoutDashboardService;
import com.stride.shared.dto.ResponseDto;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The ops payouts dashboard, across every merchant, authenticated like the rest of {@code /ops/**}.
 * A literal path, so it is matched before {@link PayoutReportController}'s {@code /{publicId}}.
 */
@RestController
@RequestMapping("/ops/payouts")
@RequiredArgsConstructor
public class PayoutDashboardController {
    private final PayoutDashboardService dashboard;

    @GetMapping("/dashboard")
    public ResponseEntity<ResponseDto> dashboard(@Valid PayoutDashboardFilterDto filters) {
        ResponseDto response = ResponseUtils.ok(dashboard.load(filters));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
