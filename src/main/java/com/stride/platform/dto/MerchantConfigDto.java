package com.stride.platform.dto;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A merchant as the dashboard sees it, with the country's name joined in so an admin never has to
 * resolve the id. Field order is the select order of {@code MerchantConfigRepository}'s
 * constructor expression.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantConfigDto {
    private Long id;
    private Long organisationId;
    private String tradingName;
    private String email;
    private Short countryId;
    private String countryName;
    private String identityStatus;
    private String merchantCode;
    private String industryMcc;
    private boolean deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
