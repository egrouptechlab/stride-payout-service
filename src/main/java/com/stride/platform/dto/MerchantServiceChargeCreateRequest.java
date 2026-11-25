package com.stride.platform.dto;

import com.stride.payout.enums.PaidBy;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Assigns a charge and fee plan to a merchant service for an effective window.
 * The start is inclusive; a null end creates an open-ended assignment.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantServiceChargeCreateRequest {
    @NotNull
    private Long chargeTypeId;
    @NotNull
    private Long feePlanId;
    @NotNull
    private PaidBy paidBy;
    private String payeeRef;
    @NotNull
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveTo;
}
