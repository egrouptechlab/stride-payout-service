package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PayoutStatus;
import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.repository.PayoutReportRepository;
import com.stride.shared.dto.PageResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class PayoutReportServiceTest {
    private final PayoutReportRepository payouts = mock(PayoutReportRepository.class);

    private final PayoutReportService service = new PayoutReportService(payouts);

    private static PayoutReportRowDto row() {
        return new PayoutReportRowDto(UUID.randomUUID(), 5L, "Acme Water", "ACME01", "payouts",
                "merchant-1", "MOBILE_WALLET", "0712345678", "600111", "Acme B2C float", "SAF_KE",
                "Safaricom", null, "KES", null, null, null, null, null, null, PayoutStatus.PENDING,
                null, null);
    }

    @Nested
    @DisplayName("Lists every merchant's payouts, with an empty filter returning everything")
    class Listing {
        @Test
        void listsAcrossAllMerchantsWithPagination() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any()))
                    .thenReturn(new PageImpl<>(List.of(row()), PageRequest.of(0, 20), 1));

            PageResponse<PayoutReportRowDto> result = service.list(new PayoutReportFilterDto());

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getContent().get(0).getMerchantTradingName()).isEqualTo("Acme Water");
        }

        @Test
        void filterIsPassedThroughUnchanged() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutReportFilterDto filters = new PayoutReportFilterDto();
            filters.setMerchantId(5L);

            service.list(filters);

            ArgumentCaptor<PayoutReportFilterDto> captured = ArgumentCaptor.forClass(PayoutReportFilterDto.class);
            org.mockito.Mockito.verify(payouts).findAllWithFilters(captured.capture(), any(), any(), any(), any(), any());
            assertThat(captured.getValue().getMerchantId()).isEqualTo(5L);
        }
    }

    @Nested
    @DisplayName("A date-only filter bound includes the whole of its last day")
    class DateBounds {
        @Test
        void convertsSubmittedToToTheExclusiveStartOfTheNextDay() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutReportFilterDto filters = new PayoutReportFilterDto();
            filters.setSubmittedTo(LocalDate.of(2026, 11, 20));

            service.list(filters);

            ArgumentCaptor<LocalDateTime> submittedTo = ArgumentCaptor.forClass(LocalDateTime.class);
            org.mockito.Mockito.verify(payouts).findAllWithFilters(any(), any(), submittedTo.capture(), any(), any(), any());
            assertThat(submittedTo.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 21, 0, 0));
        }

        @Test
        void convertsCompletedToToTheExclusiveStartOfTheNextDay() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutReportFilterDto filters = new PayoutReportFilterDto();
            filters.setCompletedTo(LocalDate.of(2026, 11, 20));

            service.list(filters);

            ArgumentCaptor<LocalDateTime> completedTo = ArgumentCaptor.forClass(LocalDateTime.class);
            org.mockito.Mockito.verify(payouts).findAllWithFilters(any(), any(), any(), any(), completedTo.capture(), any());
            assertThat(completedTo.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 21, 0, 0));
        }
    }
}
