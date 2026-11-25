package com.stride.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Supplies the editable fields of an existing fee plan. The plan code is fixed at creation and
 * therefore is not accepted in an update request.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class FeePlanUpdateRequest {
    @NotBlank
    private String name;
    @NotNull
    private Short currencyId;
    @NotBlank
    private String status;
    private String statusDescription;
}
