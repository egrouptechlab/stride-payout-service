package com.stride.platform.dto;

import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One {@code payout_charge} row with its owning payout, merchant, service, charge type and fee
 * plan joined in by {@code PayoutChargeReportRepository#findAllWithFilters}. {@code chargeTypeCode}
 * / {@code chargeTypeName} / {@code feePlanCode} / {@code feePlanName} are nullable: that join is
 * LEFT, not inner, so a charge line is never dropped from the report even if its type or plan were
 * unreachable. The constructor is the query's JPQL constructor target, so field order must match
 * its select list.
 */
@Getter
@RequiredArgsConstructor
public class PayoutChargeReportRowDto {
    private final UUID payoutPublicId;
    private final String merchantTransactionReference;
    private final PayoutStatus payoutStatus;
    private final String merchantTradingName;
    private final String merchantCode;
    private final String serviceCode;
    private final String chargeTypeCode;
    private final String chargeTypeName;
    private final String feePlanCode;
    private final String feePlanName;
    private final PaidBy paidBy;
    private final BigDecimal baseAmount;
    private final BigDecimal amount;
    private final String payeeRef;
    private final String ledgerAccountCode;
    private final String currency;
    private final LocalDateTime createdAt;
}
