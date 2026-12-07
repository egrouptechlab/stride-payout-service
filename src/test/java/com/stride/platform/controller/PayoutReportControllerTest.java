package com.stride.platform.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.service.PayoutReportService;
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

/** The ops-only {@code GET /ops/payouts} route: a filtered, paged, cross-merchant payout report. */
class PayoutReportControllerTest {
    private final PayoutReportService reports = mock(PayoutReportService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutReportController(reports)).build();

    private static PageResponse<PayoutReportRowDto> emptyPage() {
        return PageResponse.of(new PageImpl<PayoutReportRowDto>(List.of(), PageRequest.of(0, 20), 0),
                row -> row);
    }

    @Nested
    @DisplayName("Query parameters bind onto the filter DTO and reach the service unchanged")
    class Filtering {
        @Test
        void bindsQueryParametersOntoTheFilter() throws Exception {
            when(reports.list(org.mockito.ArgumentMatchers.any())).thenReturn(emptyPage());

            mvc.perform(get("/ops/payouts").param("merchantId", "5").param("providerCode", "SAF_KE"))
                    .andExpect(status().isOk());

            ArgumentCaptor<PayoutReportFilterDto> captured = ArgumentCaptor.forClass(PayoutReportFilterDto.class);
            verify(reports).list(captured.capture());
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getMerchantId()).isEqualTo(5L);
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getProviderCode()).isEqualTo("SAF_KE");
        }
    }

    @Nested
    @DisplayName("The page of payouts is returned as the payload of the shared 200 success envelope")
    class ResponseEnvelope {
        @Test
        void thePageIsTheSuccessPayload() throws Exception {
            when(reports.list(org.mockito.ArgumentMatchers.any())).thenReturn(emptyPage());

            mvc.perform(get("/ops/payouts"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.resultCode").value(200))
                    .andExpect(jsonPath("$.payload.content").isEmpty());
        }
    }
}
