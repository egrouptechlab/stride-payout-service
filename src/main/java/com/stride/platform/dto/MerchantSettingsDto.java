package com.stride.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of payout-owned merchant settings. It includes both the local merchant
 * ID and identity organisation ID so configuration can be tied to the correct merchant.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantSettingsDto {
    private Long id;
    private Long organisationId;
    private String merchantCode;
    private String industryMcc;
    private boolean system;
}
