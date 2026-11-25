package com.stride.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a seeded country. It includes the country identifiers and payout
 * availability used when configuring destinations and validating new requests.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class CountryConfigDto {
    private Short id;
    private String countryCode;
    private String alpha3Code;
    private String name;
    private String dialCode;
    private boolean enabled;
}
