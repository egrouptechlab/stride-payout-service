package com.stride.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Only the columns the dashboard/payout API own on {@code merchant}
 * ({@code merchant_code}/{@code industry_mcc}/{@code is_system}); all other fields remain identity-owned. Code and
 * MCC are required on every call: a full replace of the subset. {@code system} is optional: null leaves it as is.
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
    /** Whether Finance's system payouts (reversals, refunds, platform payments) are sent as this merchant. */
    private Boolean system;
}
