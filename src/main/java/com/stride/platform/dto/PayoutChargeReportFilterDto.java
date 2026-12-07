package com.stride.platform.dto;

import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Ops-facing search criteria for the cross-merchant payout charge report. Every filter is
 * optional; {@code payoutStatus} is the owning payout's status, and the date range is compared
 * against the charge's own {@code createdAt}, not the payout's {@code submittedAt}.
 */
@Getter
@Setter
public class PayoutChargeReportFilterDto {
    private Long merchantId;
    private Long merchantServiceId;
    private Long chargeTypeId;
    private PaidBy paidBy;
    private PayoutStatus payoutStatus;
    private UUID payoutPublicId;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate createdFrom;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate createdTo;

    @Min(0)
    private int page = 0;

    @Min(1)
    @Max(100)
    private int size = 20;
}
