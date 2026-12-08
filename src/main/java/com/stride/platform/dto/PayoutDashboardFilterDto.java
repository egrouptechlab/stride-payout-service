package com.stride.platform.dto;

import com.stride.payout.enums.PayoutType;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * The ops payouts dashboard's period, as EAT calendar days, both inclusive, and the optional
 * filters it shares by name with {@link PayoutReportFilterDto}. Every merchant unless
 * {@code merchantId} narrows it.
 */
@Getter
@Setter
public class PayoutDashboardFilterDto {
    @NotNull
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate fromDay;

    @NotNull
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate toDay;

    private Long merchantId;
    private String destinationType;
    private PayoutType payoutType;
}
