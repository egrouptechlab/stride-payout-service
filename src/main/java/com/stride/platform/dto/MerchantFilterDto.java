package com.stride.platform.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard search over every merchant. Blank text filters are ignored; {@code search} matches part
 * of the trading name, case-insensitively.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantFilterDto {
    private String search;
    private String merchantCode;
    private Long organisationId;
    private String identityStatus;
    private Short countryId;

    @Min(0)
    @Builder.Default
    private int page = 0;

    @Min(1)
    @Max(100)
    @Builder.Default
    private int size = 20;
}
