package com.stride.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Only the two columns the dashboard/payout API own on {@code merchant}
 * ({@code merchant_code}/{@code industry_mcc}); all other fields remain identity-owned. Both fields are required
 * on every call: this is a full replace of the subset, not a partial patch of either alone.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantSettingsUpdateRequest {
    @NotBlank
    @Pattern(regexp = "^[A-Z][A-Z0-9]{2,7}$")
    private String merchantCode;
    @NotBlank
    @Pattern(regexp = "^[0-9]{4}$")
    private String industryMcc;
}
