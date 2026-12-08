package com.stride.platform.controller;

import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.service.PayoutReportService;
import com.stride.shared.dto.ResponseDto;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ops-only cross-merchant payout report, single-payout detail and a merchant's payout accounts, authenticated the same way dashboard configuration is
 * (see {@code SecurityConfig.DASHBOARD_PATHS}) rather than through the merchant proxy claim.
 */
@RestController
@RequestMapping("/ops/payouts")
@RequiredArgsConstructor
public class PayoutReportController {
    private final PayoutReportService reports;

    @GetMapping
    public ResponseEntity<ResponseDto> list(@Valid PayoutReportFilterDto filters) {
        return ok(reports.list(filters));
    }

    /** A literal path, so it is matched before {@code /{publicId}}. */
    @GetMapping("/accounts")
    public ResponseEntity<ResponseDto> listAccounts(@RequestParam Long merchantId) {
        return ok(reports.listAccounts(merchantId));
    }

    /** The system merchant's accounts: where a platform payment can be paid from, with each one's provider. */
    @GetMapping("/accounts/system")
    public ResponseEntity<ResponseDto> listSystemAccounts() {
        return ok(reports.listSystemAccounts());
    }

    @GetMapping("/{publicId}")
    public ResponseEntity<ResponseDto> get(@PathVariable UUID publicId) {
        return ok(reports.get(publicId));
    }

    @GetMapping("/{publicId}/attempts")
    public ResponseEntity<ResponseDto> listAttempts(@PathVariable UUID publicId) {
        return ok(reports.listAttempts(publicId));
    }

    @GetMapping("/{publicId}/charges")
    public ResponseEntity<ResponseDto> listCharges(@PathVariable UUID publicId) {
        return ok(reports.listCharges(publicId));
    }

    @GetMapping("/{publicId}/callbacks")
    public ResponseEntity<ResponseDto> listCallbacks(@PathVariable UUID publicId) {
        return ok(reports.listCallbacks(publicId));
    }

    private ResponseEntity<ResponseDto> ok(Object payload) {
        ResponseDto response = ResponseUtils.ok(payload);
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
