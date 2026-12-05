package com.stride.platform.controller;

import com.stride.platform.dto.CurrencyStatusUpdateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.CurrencyConfigService;
import com.stride.shared.util.ResponseUtils;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes seeded currency settings to the dashboard. Status changes use soft deletion so existing
 * payouts keep their historical currency reference while new configuration can exclude it.
 */
@RestController
@RequestMapping("/config/currencies")
@RequiredArgsConstructor
public class CurrencyConfigController {

    private final CurrencyConfigService currencyConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listCurrencies() {
        ResponseDto response = ResponseUtils.ok(currencyConfigService.listAll());
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResponseDto> getById(@PathVariable Short id) {
        ResponseDto response = ResponseUtils.ok(currencyConfigService.getById(id));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto> updateStatus(@PathVariable Short id,
                                                      @Valid @RequestBody CurrencyStatusUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(currencyConfigService.setDeleted(id, request.getDeleted()));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
