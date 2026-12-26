package com.stride.platform.dto;

import com.stride.payout.enums.FeePlanStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a fee plan's identity, currency, and lifecycle state. Rate bands
 * are managed separately and are not included in this response.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class FeePlanDto {
    private Long id;
    private String code;
    private String name;
    private Short currencyId;
    private FeePlanStatus status;
    private String statusDescription;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
