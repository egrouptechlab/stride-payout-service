package com.stride.payout.controller;

import com.stride.payout.dto.IdentityCountryReference;
import com.stride.payout.dto.IdentityCurrencyReference;
import com.stride.payout.service.IdentityReferenceSyncService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Identity-to-Payout reference copy; separate from dashboard availability settings. */
@RestController
@RequestMapping("/internal/identity/reference")
@RequiredArgsConstructor
public class IdentityReferenceSyncController {
    private final IdentityReferenceSyncService sync;

    @PutMapping("/currencies/{id}")
    public ResponseEntity<Void> currency(@PathVariable Short id, @Valid @RequestBody IdentityCurrencyReference source) {
        if (!id.equals(source.getId())) throw new IllegalArgumentException("currency ID mismatch");
        sync.currency(source);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/countries/{id}")
    public ResponseEntity<Void> country(@PathVariable Short id, @Valid @RequestBody IdentityCountryReference source) {
        if (!id.equals(source.getId())) throw new IllegalArgumentException("country ID mismatch");
        sync.country(source);
        return ResponseEntity.noContent().build();
    }
}
