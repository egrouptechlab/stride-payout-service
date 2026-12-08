package com.stride.platform.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Supplies the editable fields of a tariff; its provider and send type are fixed at creation. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ProviderTariffUpdateRequest {
    @NotNull
    private Long chargeTypeId;
    @NotNull
    private Long feePlanId;
    @NotNull
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveTo;
}
