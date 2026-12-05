package com.stride.platform.controller;

import com.stride.platform.dto.CountryStatusUpdateRequest;
import com.stride.shared.dto.ResponseDto;
import com.stride.platform.service.CountryConfigService;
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
 * Exposes seeded country information to the dashboard and controls payout availability. A status
 * change preserves country identifiers and dialing metadata used by existing records.
 */
@RestController
@RequestMapping("/config/countries")
@RequiredArgsConstructor
public class CountryConfigController {

    private final CountryConfigService countryConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> listCountries() {
        ResponseDto response = ResponseUtils.ok(countryConfigService.listAll());
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResponseDto> getById(@PathVariable Short id) {
        ResponseDto response = ResponseUtils.ok(countryConfigService.getById(id));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto> updateStatus(@PathVariable Short id,
                                                      @Valid @RequestBody CountryStatusUpdateRequest request) {
        ResponseDto response = ResponseUtils.ok(countryConfigService.setEnabled(id, request.getEnabled()));
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
