package com.stride.platform.dto;

import com.stride.payout.enums.PayoutType;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Supplies a new provider tariff. {@code chargeTypeId} must be a charge type of category
 * {@code PROVIDER}; {@code feePlanId} prices it. An open-ended tariff leaves {@code effectiveTo} null.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ProviderTariffCreateRequest {
    @NotNull
    private Long paymentProviderId;
    @NotNull
    private PayoutType payoutType;
    @NotNull
    private Long chargeTypeId;
    @NotNull
    private Long feePlanId;
    @NotNull
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveTo;
}
