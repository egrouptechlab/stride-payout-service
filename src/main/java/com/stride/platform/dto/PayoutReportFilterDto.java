package com.stride.platform.dto;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Ops-facing search criteria for the cross-merchant payout report. Unlike the merchant-facing
 * {@link com.stride.payout.dto.PayoutFilterDto}, {@code merchantId} is a real filter field here -
 * this route is not merchant-scoped, so there is no claim to derive ownership from instead.
 */
@Getter
@Setter
public class PayoutReportFilterDto {
    private PayoutStatus status;
    private String destinationType;
    private PayoutType payoutType;
    private Long merchantId;
    private Long merchantServiceId;
    private String payoutAccountIdentifier;
    private String providerCode;
    private String merchantTransactionReference;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate submittedFrom;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate submittedTo;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate completedFrom;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate completedTo;

    private BigDecimal minAmount;
    private BigDecimal maxAmount;

    @Min(0)
    private int page = 0;

    @Min(1)
    @Max(100)
    private int size = 20;
}
