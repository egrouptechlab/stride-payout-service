package com.stride.platform.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Requests a change to a currency's soft-deletion status. This preserves the seeded currency
 * record for historical references while controlling its availability for new configuration.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class CurrencyStatusUpdateRequest {
    @NotNull
    private Boolean deleted;
}
