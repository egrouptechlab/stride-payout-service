package com.stride.platform.service;

import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.repository.PayoutReportRepository;
import com.stride.shared.dto.PageResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Ops-facing payout report across every merchant, with merchant/service/account/provider names
 * already joined into each row. Not merchant-scoped: unlike the merchant self-service list, this
 * route takes {@code merchantId} as a real filter field.
 */
@Service
@RequiredArgsConstructor
public class PayoutReportService {
    private final PayoutReportRepository payouts;

    /**
     * A date-only bound is converted to a start/end-of-day {@code LocalDateTime} before it can
     * compare against {@code submittedAt}/{@code completedAt}: a {@code *To} date includes the
     * whole of that day, via an exclusive upper bound one day later.
     */
    public PageResponse<PayoutReportRowDto> list(PayoutReportFilterDto filters) {
        Page<PayoutReportRowDto> page = payouts.findAllWithFilters(filters,
                startOfDay(filters.getSubmittedFrom()), endOfDayExclusive(filters.getSubmittedTo()),
                startOfDay(filters.getCompletedFrom()), endOfDayExclusive(filters.getCompletedTo()),
                PageRequest.of(filters.getPage(), filters.getSize()));
        return PageResponse.of(page, Function.identity());
    }

    private LocalDateTime startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    private LocalDateTime endOfDayExclusive(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay();
    }
}
