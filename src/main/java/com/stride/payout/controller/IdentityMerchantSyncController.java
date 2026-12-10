package com.stride.payout.controller;

import com.stride.payout.dto.MerchantIdentitySyncRequest;
import com.stride.payout.service.MerchantSyncService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Internal Identity-to-Payout API for synchronously creating or updating a merchant snapshot. */
@RestController
@RequestMapping("/internal/identity/merchants")
@RequiredArgsConstructor
@Validated
public class IdentityMerchantSyncController {
    private final MerchantSyncService merchantSyncService;

    @PutMapping("/{organisationId}")
    public ResponseEntity<Void> sync(@PathVariable @Positive Long organisationId,
                                     @Valid @RequestBody MerchantIdentitySyncRequest request) {
        merchantSyncService.sync(organisationId, request);
        return ResponseEntity.noContent().build();
    }
}
