package com.stride.platform.service;

import com.stride.platform.dto.PayoutChargeReportDto;
import com.stride.platform.dto.PayoutChargeReportFilterDto;
import com.stride.platform.dto.PayoutChargeReportRowDto;
import com.stride.platform.repository.PayoutChargeReportRepository;
import com.stride.shared.dto.PageResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Ops-facing payout-charge report across every merchant: one row per fee line, newest first,
 * with the charge amount summed per currency over every row the same filters match - not just
 * the current page. The list and the totals share the exact same filter and date bounds so the
 * totals can never drift from the rows shown above them.
 */
@Service
@RequiredArgsConstructor
public class PayoutChargeReportService {
    private final PayoutChargeReportRepository charges;

    public PayoutChargeReportDto list(PayoutChargeReportFilterDto filters) {
        LocalDateTime createdFrom = startOfDay(filters.getCreatedFrom());
        LocalDateTime createdTo = endOfDayExclusive(filters.getCreatedTo());
        Page<PayoutChargeReportRowDto> page = charges.findAllWithFilters(filters, createdFrom, createdTo,
                PageRequest.of(filters.getPage(), filters.getSize()));
        return new PayoutChargeReportDto(PageResponse.of(page, Function.identity()),
                charges.sumAmountByCurrency(filters, createdFrom, createdTo));
    }

    private LocalDateTime startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    private LocalDateTime endOfDayExclusive(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay();
    }
}
