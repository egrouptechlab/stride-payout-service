package com.stride.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Supplies the identity and currency for a new fee plan. Rate bands are configured after the
 * plan exists, so this request does not define how individual amounts are priced.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class FeePlanCreateRequest {
    @NotBlank
    private String code;
    @NotBlank
    private String name;
    @NotNull
    private Short currencyId;
}
