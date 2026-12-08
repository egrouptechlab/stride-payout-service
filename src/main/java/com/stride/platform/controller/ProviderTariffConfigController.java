package com.stride.platform.controller;

import com.stride.platform.dto.ProviderTariffCreateRequest;
import com.stride.platform.dto.ProviderTariffUpdateRequest;
import com.stride.platform.service.ProviderTariffConfigService;
import com.stride.shared.dto.ResponseDto;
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
 * Manages provider tariffs through the dashboard: what a payment provider charges for each kind of
 * send. The fee itself comes from the tariff's fee plan, maintained by {@link FeePlanTierConfigController}.
 */
@RestController
@RequestMapping("/config/provider-tariffs")
@RequiredArgsConstructor
public class ProviderTariffConfigController {

    private final ProviderTariffConfigService tariffConfigService;

    @GetMapping
    public ResponseEntity<ResponseDto> list() {
        return respond(tariffConfigService.listAll());
    }

    @PostMapping
    public ResponseEntity<ResponseDto> create(@Valid @RequestBody ProviderTariffCreateRequest request) {
        return respond(tariffConfigService.create(request));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto> update(@PathVariable Long id,
            @Valid @RequestBody ProviderTariffUpdateRequest request) {
        return respond(tariffConfigService.update(id, request));
    }

    @PostMapping("/{id}/deactivate")
    public ResponseEntity<ResponseDto> deactivate(@PathVariable Long id) {
        return respond(tariffConfigService.deactivate(id));
    }

    private ResponseEntity<ResponseDto> respond(Object payload) {
        ResponseDto response = ResponseUtils.ok(payload);
        return new ResponseEntity<>(response, response.getHttpStatus());
    }
}
