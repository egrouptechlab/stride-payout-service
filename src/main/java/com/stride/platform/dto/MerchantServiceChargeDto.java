package com.stride.platform.dto;

import com.stride.payout.enums.PaidBy;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a merchant service charge assignment. It shows the applicable
 * date range, fee plan, payer, and payee reference used to resolve the charge.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantServiceChargeDto {
    private Long id;
    private Long merchantServiceId;
    private Long chargeTypeId;
    private Long feePlanId;
    private PaidBy paidBy;
    private String payeeRef;
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveTo;
}
