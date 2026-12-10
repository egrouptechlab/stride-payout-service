package com.stride.platform.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportPageDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.dto.PayoutTotalDto;
import com.stride.platform.service.PayoutReportService;
import com.stride.shared.dto.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

/**
 * The ops-only {@code /ops/payouts} routes: the filtered, paged, cross-merchant payout report,
 * the single-payout detail, attempts, charges and callbacks reads behind it, and a merchant's
 * payout accounts.
 */
class PayoutReportControllerTest {
    private final PayoutReportService reports = mock(PayoutReportService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutReportController(reports)).build();

    private static PayoutReportPageDto emptyPage() {
        return new PayoutReportPageDto(
                PageResponse.of(new PageImpl<PayoutReportRowDto>(List.of(), PageRequest.of(0, 20), 0), row -> row),
                List.of());
    }

    private static PayoutReportRowDto row(UUID publicId) {
        return new PayoutReportRowDto(publicId, 5L, "Acme Water", "ACME01", "payouts", "merchant-1",
                "MOBILE_MONEY", "254712345678", "Jane Wanjiru", "600111", "Acme B2C float", "SAF_KE",
                "Safaricom", new BigDecimal("100.00"), "KES", BigDecimal.ZERO, new BigDecimal("5.00"),
                "req-1", "txn-1", LocalDateTime.of(2026, 11, 20, 9, 0), LocalDateTime.of(2026, 11, 20, 9, 1),
                LocalDateTime.of(2026, 11, 20, 9, 2), LocalDateTime.of(2026, 11, 20, 9, 3),
                PayoutStatus.SUCCESS, "Provider confirmed payout", null, null, PayoutType.PAYOUT);
    }

    @Nested
    @DisplayName("Query parameters bind onto the filter DTO and reach the service unchanged")
    class Filtering {
        @Test
        void bindsQueryParametersOntoTheFilter() throws Exception {
            when(reports.list(any())).thenReturn(emptyPage());

            mvc.perform(get("/ops/payouts").param("merchantId", "5").param("providerCode", "SAF_KE"))
                    .andExpect(status().isOk());

            ArgumentCaptor<PayoutReportFilterDto> captured = ArgumentCaptor.forClass(PayoutReportFilterDto.class);
            verify(reports).list(captured.capture());
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getMerchantId()).isEqualTo(5L);
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getProviderCode()).isEqualTo("SAF_KE");
        }

        @Test
        void bindsTheCompletedDayRange() throws Exception {
            when(reports.list(any())).thenReturn(emptyPage());

            mvc.perform(get("/ops/payouts").param("status", "SUCCESS")
                            .param("completedFrom", "2026-12-01").param("completedTo", "2026-12-07"))
                    .andExpect(status().isOk());

            ArgumentCaptor<PayoutReportFilterDto> captured = ArgumentCaptor.forClass(PayoutReportFilterDto.class);
            verify(reports).list(captured.capture());
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getCompletedFrom())
                    .isEqualTo(java.time.LocalDate.of(2026, 12, 1));
            org.assertj.core.api.Assertions.assertThat(captured.getValue().getCompletedTo())
                    .isEqualTo(java.time.LocalDate.of(2026, 12, 7));
        }
    }

    @Nested
    @DisplayName("The page of payouts is returned as the payload of the shared 200 success envelope")
    class ResponseEnvelope {
        @Test
        void thePageIsTheSuccessPayload() throws Exception {
            when(reports.list(any())).thenReturn(emptyPage());

            mvc.perform(get("/ops/payouts"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.resultCode").value(200))
                    .andExpect(jsonPath("$.payload.content").isEmpty());
        }

        @Test
        void thePageIsFlattenedBesideThePerCurrencyTotals() throws Exception {
            when(reports.list(any())).thenReturn(new PayoutReportPageDto(
                    PageResponse.of(new PageImpl<PayoutReportRowDto>(List.of(), PageRequest.of(0, 20), 0), r -> r),
                    List.of(new PayoutTotalDto("KES", new BigDecimal("1500.00"), new BigDecimal("30.00"),
                            new BigDecimal("12.50")))));

            mvc.perform(get("/ops/payouts"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload.content").isArray())
                    .andExpect(jsonPath("$.payload.page").value(0))
                    .andExpect(jsonPath("$.payload.totalElements").value(0))
                    .andExpect(jsonPath("$.payload.totals[0].currency").value("KES"))
                    .andExpect(jsonPath("$.payload.totals[0].totalAmount").value(1500.00))
                    .andExpect(jsonPath("$.payload.totals[0].customerCharges").value(30.00))
                    .andExpect(jsonPath("$.payload.totals[0].merchantCharges").value(12.50));
        }

        @Test
        void eachRowCarriesTheRecipientNameAndItsCreatedAndUpdatedTimes() throws Exception {
            UUID publicId = UUID.randomUUID();
            when(reports.list(any())).thenReturn(new PayoutReportPageDto(PageResponse.of(
                    new PageImpl<>(List.of(row(publicId)), PageRequest.of(0, 20), 1), r -> r), List.of()));

            mvc.perform(get("/ops/payouts"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload.content[0].recipientName").value("Jane Wanjiru"))
                    .andExpect(jsonPath("$.payload.content[0].createdAt").exists())
                    .andExpect(jsonPath("$.payload.content[0].updatedAt").exists());
        }
    }

    @Nested
    @DisplayName("A single payout is read cross-merchant by public ID, in the success envelope, or 404 if unknown")
    class Detail {
        @Test
        void returnsTheRowAsThePayload() throws Exception {
            UUID publicId = UUID.randomUUID();
            when(reports.get(publicId)).thenReturn(row(publicId));

            mvc.perform(get("/ops/payouts/{publicId}", publicId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.payload.payoutId").value(publicId.toString()))
                    .andExpect(jsonPath("$.payload.merchantTradingName").value("Acme Water"))
                    .andExpect(jsonPath("$.payload.recipientName").value("Jane Wanjiru"));
        }

        @Test
        void anUnknownPublicIdIsA404() throws Exception {
            UUID publicId = UUID.randomUUID();
            when(reports.get(publicId)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));

            mvc.perform(get("/ops/payouts/{publicId}", publicId)).andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("A payout's attempts, charges and callbacks are read cross-merchant by public ID, in the success envelope")
    class Timeline {
        @Test
        void attemptsAreThePayload() throws Exception {
            UUID publicId = UUID.randomUUID();
            when(reports.listAttempts(publicId)).thenReturn(List.of(new PayoutAttemptResponse(1, "SAF_KE",
                    "Safaricom", PayoutAttemptState.SETTLED, "0", "Success", null, null, 1)));

            mvc.perform(get("/ops/payouts/{publicId}/attempts", publicId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload[0].attemptNumber").value(1))
                    .andExpect(jsonPath("$.payload[0].providerName").value("Safaricom"));
        }

        @Test
        void chargesAreThePayload() throws Exception {
            UUID publicId = UUID.randomUUID();
            when(reports.listCharges(publicId)).thenReturn(List.of(new PayoutChargeResponse("TRANSFER_FEE",
                    "Transfer fee", new BigDecimal("100.00"), new BigDecimal("5.00"), PaidBy.MERCHANT, "4010")));

            mvc.perform(get("/ops/payouts/{publicId}/charges", publicId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload[0].chargeTypeCode").value("TRANSFER_FEE"))
                    .andExpect(jsonPath("$.payload[0].paidBy").value("MERCHANT"));
        }

        @Test
        void callbacksAreThePayload() throws Exception {
            UUID publicId = UUID.randomUUID();
            when(reports.listCallbacks(publicId)).thenReturn(List.of(new PayoutCallbackResponse("B2C_RESULT",
                    "req-1", "txn-1", "0", "MATCHED", "OK", null)));

            mvc.perform(get("/ops/payouts/{publicId}/callbacks", publicId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload[0].messageType").value("B2C_RESULT"))
                    .andExpect(jsonPath("$.payload[0].decision").value("MATCHED"));
        }
    }

    @Nested
    @DisplayName("A merchant's payout accounts are read by merchant ID, which is required")
    class Accounts {
        @Test
        void accountsAreThePayload() throws Exception {
            when(reports.listAccounts(5L)).thenReturn(List.of(new MerchantPayoutAccountResponse(31L, "MOBILE_WALLET",
                    "600111", "Acme B2C float", "KES", "SAF_KE", "Safaricom", "ACTIVE", "ACTIVE")));

            mvc.perform(get("/ops/payouts/accounts").param("merchantId", "5"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload[0].identifier").value("600111"))
                    .andExpect(jsonPath("$.payload[0].providerCode").value("SAF_KE"));
        }

        @Test
        void theSystemMerchantsAccountsNeedNoMerchantId() throws Exception {
            when(reports.listSystemAccounts()).thenReturn(List.of(new MerchantPayoutAccountResponse(32L, "BANK_ACCOUNT",
                    "0100200300", "I&M float", "KES", "IM_BANK", "I&M Bank", "ACTIVE", "ACTIVE")));

            mvc.perform(get("/ops/payouts/accounts/system"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload[0].identifier").value("0100200300"))
                    .andExpect(jsonPath("$.payload[0].payoutAccountId").value(32))
                    .andExpect(jsonPath("$.payload[0].providerCode").value("IM_BANK"));
        }

        @Test
        void refusesARequestWithoutMerchantId() throws Exception {
            mvc.perform(get("/ops/payouts/accounts")).andExpect(status().isBadRequest());
        }
    }
}
