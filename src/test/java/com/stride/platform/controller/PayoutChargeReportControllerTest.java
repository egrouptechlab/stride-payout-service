package com.stride.platform.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.platform.dto.PayoutChargeReportDto;
import com.stride.platform.dto.PayoutChargeReportFilterDto;
import com.stride.platform.dto.PayoutChargeReportRowDto;
import com.stride.platform.service.PayoutChargeReportService;
import com.stride.shared.dto.PageResponse;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The ops-only {@code GET /ops/payouts/charges} route: a filtered, paged charge report with totals. */
class PayoutChargeReportControllerTest {
    private final PayoutChargeReportService reports = mock(PayoutChargeReportService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutChargeReportController(reports)).build();

    private static PayoutChargeReportDto emptyReport() {
        return new PayoutChargeReportDto(
                PageResponse.of(new PageImpl<PayoutChargeReportRowDto>(List.of(), PageRequest.of(0, 20), 0), row -> row),
                List.of());
    }

    @Nested
    @DisplayName("Query parameters bind onto the filter DTO and reach the service unchanged")
    class Filtering {
        @Test
        void bindsQueryParametersOntoTheFilter() throws Exception {
            when(reports.list(org.mockito.ArgumentMatchers.any())).thenReturn(emptyReport());

            mvc.perform(get("/ops/payouts/charges").param("merchantId", "5"))
                    .andExpect(status().isOk());

            ArgumentCaptor<PayoutChargeReportFilterDto> captured =
                    ArgumentCaptor.forClass(PayoutChargeReportFilterDto.class);
            verify(reports).list(captured.capture());
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getMerchantId()).isEqualTo(5L);
        }
    }

    @Nested
    @DisplayName("The page and its totals are returned together as the payload of the shared 200 success envelope")
    class ResponseEnvelope {
        @Test
        void thePageAndTotalsAreTheSuccessPayload() throws Exception {
            when(reports.list(org.mockito.ArgumentMatchers.any())).thenReturn(emptyReport());

            mvc.perform(get("/ops/payouts/charges"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.payload.content").isEmpty())
                    .andExpect(jsonPath("$.payload.totals").isEmpty());
        }
    }
}
