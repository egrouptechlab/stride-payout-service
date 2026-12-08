package com.stride.platform.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.enums.PayoutType;
import com.stride.platform.dto.PayoutDashboardDto;
import com.stride.platform.dto.PayoutDashboardFilterDto;
import com.stride.platform.service.PayoutDashboardService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** {@code GET /ops/payouts/dashboard}: the period and filters bind, and money reaches the JSON as strings. */
class PayoutDashboardControllerTest {
    private final PayoutDashboardService dashboard = mock(PayoutDashboardService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutDashboardController(dashboard)).build();

    private static PayoutDashboardDto sample() {
        return new PayoutDashboardDto(
                List.of(new PayoutDashboardDto.PaidOut("KES", 5, "9007199254740993.01", "25.00")),
                new PayoutDashboardDto.SuccessRate(5, 6, 8333),
                new PayoutDashboardDto.CompletionSeconds(5, 40L, 90L),
                new PayoutDashboardDto.Payouts(6, Map.of("SUCCESS", 5L)),
                List.of(), List.of(), List.of(),
                new PayoutDashboardDto.Series("hour", List.of()),
                new PayoutDashboardDto.Previous("2026-12-07", "2026-12-07", List.of(),
                        new PayoutDashboardDto.SuccessRate(0, 0, null),
                        new PayoutDashboardDto.CompletionSeconds(0, null, null),
                        new PayoutDashboardDto.Series("hour", List.of())));
    }

    @Test
    void bindsThePeriodAndFilters() throws Exception {
        when(dashboard.load(any())).thenReturn(sample());

        mvc.perform(get("/ops/payouts/dashboard").param("fromDay", "2026-12-08").param("toDay", "2026-12-08")
                        .param("merchantId", "7").param("destinationType", "MOBILE_MONEY").param("payoutType", "PAYOUT"))
                .andExpect(status().isOk());

        ArgumentCaptor<PayoutDashboardFilterDto> captured = ArgumentCaptor.forClass(PayoutDashboardFilterDto.class);
        verify(dashboard).load(captured.capture());
        assertThat(captured.getValue().getFromDay()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(captured.getValue().getMerchantId()).isEqualTo(7L);
        assertThat(captured.getValue().getDestinationType()).isEqualTo("MOBILE_MONEY");
        assertThat(captured.getValue().getPayoutType()).isEqualTo(PayoutType.PAYOUT);
    }

    @Test
    void thePeriodIsRequired() throws Exception {
        mvc.perform(get("/ops/payouts/dashboard").param("fromDay", "2026-12-08")).andExpect(status().isBadRequest());
    }

    @Test
    void moneyIsAStringAndAnEmptyRateIsNull() throws Exception {
        when(dashboard.load(any())).thenReturn(sample());

        mvc.perform(get("/ops/payouts/dashboard").param("fromDay", "2026-12-08").param("toDay", "2026-12-08"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.payload.paidOut[0].amount").value("9007199254740993.01"))
                .andExpect(jsonPath("$.payload.successRate.rateBps").value(8333))
                .andExpect(jsonPath("$.payload.payouts.byStatus.SUCCESS").value(5))
                .andExpect(jsonPath("$.payload.previous.fromDay").value("2026-12-07"))
                .andExpect(jsonPath("$.payload.previous.successRate").value(org.hamcrest.Matchers.hasKey("rateBps")))
                .andExpect(jsonPath("$.payload.previous.successRate.rateBps").value(org.hamcrest.Matchers.nullValue()));
    }
}
