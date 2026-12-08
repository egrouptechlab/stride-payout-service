package com.stride.platform.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.stride.shared.dto.PageResponse;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * A page of the ops payout report, flattened into the usual page envelope, plus the amount and
 * both charges summed per currency over every row matching the filters (not just this page).
 */
@Getter
@RequiredArgsConstructor
public class PayoutReportPageDto {
    @JsonUnwrapped
    private final PageResponse<PayoutReportRowDto> page;
    private final List<PayoutTotalDto> totals;
}
