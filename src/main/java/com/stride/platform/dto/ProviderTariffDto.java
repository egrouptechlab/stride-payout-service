package com.stride.platform.dto;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.PayoutType;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Dashboard representation of a provider tariff: which provider fee applies to which send type, and when. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ProviderTariffDto {
    private Long id;
    private Long paymentProviderId;
    private PayoutType payoutType;
    private Long chargeTypeId;
    private Long feePlanId;
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveTo;
    private ActiveStatus status;
}
