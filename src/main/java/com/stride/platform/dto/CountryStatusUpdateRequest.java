package com.stride.platform.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Requests a change to payout availability for a seeded country. Country identifiers and dialing
 * metadata remain stable when this flag changes.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class CountryStatusUpdateRequest {
    @NotNull
    private Boolean enabled;
}
