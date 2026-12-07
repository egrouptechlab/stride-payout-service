package com.stride.platform.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.stride.shared.dto.PageResponse;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * A page of the payout charge report, flattened into the usual page envelope, plus the charge
 * amount summed per currency over every row matching the filters - not just this page.
 */
@Getter
@RequiredArgsConstructor
public class PayoutChargeReportDto {
    @JsonUnwrapped
    private final PageResponse<PayoutChargeReportRowDto> page;
    private final List<ChargeTotalDto> totals;
}
