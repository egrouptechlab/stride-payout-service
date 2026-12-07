package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutStatus;
import com.stride.platform.dto.ChargeTotalDto;
import com.stride.platform.dto.PayoutChargeReportDto;
import com.stride.platform.dto.PayoutChargeReportFilterDto;
import com.stride.platform.dto.PayoutChargeReportRowDto;
import com.stride.platform.repository.PayoutChargeReportRepository;
import java.math.BigDecimal;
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

class PayoutChargeReportServiceTest {
    private final PayoutChargeReportRepository charges = mock(PayoutChargeReportRepository.class);

    private final PayoutChargeReportService service = new PayoutChargeReportService(charges);

    private static PayoutChargeReportRowDto row() {
        return new PayoutChargeReportRowDto(UUID.randomUUID(), "merchant-1", PayoutStatus.SUCCESS,
                "Acme Water", "ACME01", "payouts", "PAYOUT_FEE", "Payout fee", "STANDARD", "Standard plan",
                PaidBy.MERCHANT, new BigDecimal("100.00"), new BigDecimal("5.00"), null, "4000-FEES",
                "KES", LocalDateTime.of(2026, 11, 20, 10, 0));
    }

    @Nested
    @DisplayName("Lists every merchant's charge lines, paged, alongside the amount summed per currency")
    class Listing {
        @Test
        void listsChargesWithTotalsByCurrency() {
            when(charges.findAllWithFilters(any(), any(), any(), any()))
                    .thenReturn(new PageImpl<>(List.of(row()), PageRequest.of(0, 20), 1));
            when(charges.sumAmountByCurrency(any(), any(), any()))
                    .thenReturn(List.of(new ChargeTotalDto("KES", new BigDecimal("5.00"))));

            PayoutChargeReportDto result = service.list(new PayoutChargeReportFilterDto());

            assertThat(result.getPage().getContent()).hasSize(1);
            assertThat(result.getPage().getContent().get(0).getChargeTypeName()).isEqualTo("Payout fee");
            assertThat(result.getTotals()).singleElement().satisfies(total -> {
                assertThat(total.getCurrency()).isEqualTo("KES");
                assertThat(total.getTotalAmount()).isEqualTo(new BigDecimal("5.00"));
            });
        }

        @Test
        void totalsQueryIsRunWithTheSameFilterAndDateBoundsAsTheList() {
            when(charges.findAllWithFilters(any(), any(), any(), any())).thenReturn(Page.empty());
            when(charges.sumAmountByCurrency(any(), any(), any())).thenReturn(List.of());
            PayoutChargeReportFilterDto filters = new PayoutChargeReportFilterDto();
            filters.setMerchantId(5L);
            filters.setCreatedTo(LocalDate.of(2026, 11, 20));

            service.list(filters);

            ArgumentCaptor<PayoutChargeReportFilterDto> listFilter =
                    ArgumentCaptor.forClass(PayoutChargeReportFilterDto.class);
            ArgumentCaptor<LocalDateTime> listCreatedTo = ArgumentCaptor.forClass(LocalDateTime.class);
            org.mockito.Mockito.verify(charges).findAllWithFilters(listFilter.capture(), any(), listCreatedTo.capture(), any());

            ArgumentCaptor<PayoutChargeReportFilterDto> totalsFilter =
                    ArgumentCaptor.forClass(PayoutChargeReportFilterDto.class);
            ArgumentCaptor<LocalDateTime> totalsCreatedTo = ArgumentCaptor.forClass(LocalDateTime.class);
            org.mockito.Mockito.verify(charges).sumAmountByCurrency(totalsFilter.capture(), any(), totalsCreatedTo.capture());

            assertThat(listFilter.getValue().getMerchantId()).isEqualTo(5L);
            assertThat(totalsFilter.getValue().getMerchantId()).isEqualTo(5L);
            assertThat(listCreatedTo.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 21, 0, 0));
            assertThat(totalsCreatedTo.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 21, 0, 0));
        }
    }
}
