package com.stride.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a seeded currency and its soft-deletion status. Deleted currencies
 * remain identifiable in historical data but are unavailable for new use.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class CurrencyConfigDto {
    private Short id;
    private String currencyCode;
    private String name;
    private boolean deleted;
}
