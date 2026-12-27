package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.payout.service.PayoutLookupService;
import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportPageDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.dto.PayoutTotalDto;
import com.stride.platform.repository.PayoutReportRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.server.ResponseStatusException;

class PayoutReportServiceTest {
    private final PayoutReportRepository payouts = mock(PayoutReportRepository.class);

    private final PayoutAttemptRepository attemptRepository = mock(PayoutAttemptRepository.class);

    private final ProviderPayoutCallbackRepository callbackRepository = mock(ProviderPayoutCallbackRepository.class);

    private final PayoutChargeRepository chargeRepository = mock(PayoutChargeRepository.class);

    private final PayoutLookupService lookups = mock(PayoutLookupService.class);

    private final PayoutReportService service = new PayoutReportService(payouts, attemptRepository, callbackRepository, chargeRepository, lookups);

    private static PayoutReportRowDto row() {
        return new PayoutReportRowDto(UUID.randomUUID(), 5L, "Acme Water", "ACME01", "payouts",
                "merchant-1", "MOBILE_WALLET", "0712345678", null, "600111", "Acme B2C float", "SAF_KE",
                "Safaricom", null, "KES", null, null, null, null, null, null, null, null, PayoutStatus.PENDING,
                null, null, null, null);
    }

    private static PayoutReportRowDto failedRow() {
        return new PayoutReportRowDto(UUID.randomUUID(), 5L, "Acme Water", "ACME01", "payouts",
                "merchant-1", "MOBILE_WALLET", "0712345678", null, "600111", "Acme B2C float", "SAF_KE",
                "Safaricom", null, "KES", null, null, null, null, null, null, null, null, PayoutStatus.FAILED,
                "Provider reported failure", "SFC_IC0003", "Receiver party is invalid", null);
    }

    @Nested
    @DisplayName("Lists every merchant's payouts, with an empty filter returning everything")
    class Listing {
        @Test
        void listsAcrossAllMerchantsWithPagination() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any()))
                    .thenReturn(new PageImpl<>(List.of(row()), PageRequest.of(0, 20), 1));

            PayoutReportPageDto result = service.list(new PayoutReportFilterDto());

            assertThat(result.getPage().getContent()).hasSize(1);
            assertThat(result.getPage().getTotalElements()).isEqualTo(1);
            assertThat(result.getPage().getContent().get(0).getMerchantTradingName()).isEqualTo("Acme Water");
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
    @DisplayName("Per-currency totals cover every matching row, with the same filters and day bounds as the page")
    class Totals {
        @Test
        void returnsTheRepositorysPerCurrencyTotalsBesideThePage() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutTotalDto kes = new PayoutTotalDto("KES", new BigDecimal("1500.00"), new BigDecimal("30.00"),
                    new BigDecimal("12.50"));
            when(payouts.sumByCurrency(any(), any(), any(), any(), any())).thenReturn(List.of(kes));

            PayoutReportPageDto result = service.list(new PayoutReportFilterDto());

            assertThat(result.getTotals()).containsExactly(kes);
        }

        @Test
        void totalsGetTheSameFilterAndCompletedDayBoundsAsThePage() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutReportFilterDto filters = new PayoutReportFilterDto();
            filters.setStatus(PayoutStatus.SUCCESS);
            filters.setCompletedFrom(LocalDate.of(2026, 12, 1));
            filters.setCompletedTo(LocalDate.of(2026, 12, 7));

            service.list(filters);

            ArgumentCaptor<PayoutReportFilterDto> filter = ArgumentCaptor.forClass(PayoutReportFilterDto.class);
            ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
            ArgumentCaptor<LocalDateTime> to = ArgumentCaptor.forClass(LocalDateTime.class);
            org.mockito.Mockito.verify(payouts)
                    .sumByCurrency(filter.capture(), any(), any(), from.capture(), to.capture());
            assertThat(filter.getValue().getStatus()).isEqualTo(PayoutStatus.SUCCESS);
            assertThat(from.getValue()).isEqualTo(LocalDateTime.of(2026, 12, 1, 0, 0));
            assertThat(to.getValue()).isEqualTo(LocalDateTime.of(2026, 12, 8, 0, 0));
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

    @Nested
    @DisplayName("A single payout is read cross-merchant by its public ID, or 404 if no such payout exists")
    class Get {
        @Test
        void returnsTheRowForAnExistingPayout() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.of(row()));

            PayoutReportRowDto result = service.get(publicId);

            assertThat(result.getMerchantTradingName()).isEqualTo("Acme Water");
        }

        @Test
        void rejectsAnUnknownPublicId() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.get(publicId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void exposesTheProvidersFailureReasonForAFailedPayout() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.of(failedRow()));

            PayoutReportRowDto result = service.get(publicId);

            assertThat(result.getResultCode()).isEqualTo("SFC_IC0003");
            assertThat(result.getResultDescription()).isEqualTo("Receiver party is invalid");
        }
    }

    @Nested
    @DisplayName("Masks a personal bank/I&M account before a row ever leaves the service; a phone or public paybill/till shortcode stays whole (rule 2)")
    class DestinationMasking {
        private PayoutReportRowDto rowFor(String destinationType, String destinationAccount) {
            return new PayoutReportRowDto(UUID.randomUUID(), 5L, "Acme Water", "ACME01", "payouts",
                    "merchant-1", destinationType, destinationAccount, null, "600111", "Acme B2C float", "SAF_KE",
                    "Safaricom", null, "KES", null, null, null, null, null, null, null, null, PayoutStatus.PENDING,
                    null, null, null, null);
        }

        @Test
        void masksABankAccountInTheList() {
            when(payouts.findAllWithFilters(any(), any(), any(), any(), any(), any())).thenReturn(
                    new PageImpl<>(List.of(rowFor("BANK", "0123456789012")), PageRequest.of(0, 20), 1));

            PayoutReportPageDto result = service.list(new PayoutReportFilterDto());

            assertThat(result.getPage().getContent().get(0).getDestinationAccount()).isEqualTo("0123456***012");
        }

        @Test
        void masksAnImAccountOnTheSingleRead() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.of(rowFor("IM_ACCOUNT", "0100200300")));

            PayoutReportRowDto result = service.get(publicId);

            assertThat(result.getDestinationAccount()).isEqualTo("0100***300");
        }

        @Test
        void leavesAMobileMoneyNumberWhole() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.of(rowFor("MOBILE_MONEY", "254712345678")));

            PayoutReportRowDto result = service.get(publicId);

            assertThat(result.getDestinationAccount()).isEqualTo("254712345678");
        }

        @Test
        void leavesAPaybillOrTillShortcodeWhole() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.of(rowFor("PAYBILL", "400200")));

            assertThat(service.get(publicId).getDestinationAccount()).isEqualTo("400200");

            UUID tillPublicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(tillPublicId)).thenReturn(Optional.of(rowFor("TILL", "123456")));

            assertThat(service.get(tillPublicId).getDestinationAccount()).isEqualTo("123456");
        }

        @Test
        void keepsEveryOtherFieldUnchangedWhileMasking() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findRowByPublicId(publicId)).thenReturn(Optional.of(rowFor("BANK", "0123456789012")));

            PayoutReportRowDto result = service.get(publicId);

            assertThat(result.getMerchantTradingName()).isEqualTo("Acme Water");
            assertThat(result.getPayoutAccountIdentifier()).isEqualTo("600111");
            assertThat(result.getStatus()).isEqualTo(PayoutStatus.PENDING);
        }
    }

    @Nested
    @DisplayName("A payout's attempts are listed cross-merchant by its public ID, empty before dispatch, or 404 if unknown")
    class Attempts {
        @Test
        void rejectsAnUnknownPublicId() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listAttempts(publicId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsEmptyAttemptsForPayoutNotYetDispatched() {
            UUID publicId = UUID.randomUUID();
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(publicId);
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.of(payout));
            when(attemptRepository.findAttemptResponsesByPayoutId(9L)).thenReturn(List.of());

            assertThat(service.listAttempts(publicId)).isEmpty();
        }

        @Test
        void mapsAttemptFields() {
            UUID publicId = UUID.randomUUID();
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(publicId);
            PayoutAttemptResponse attempt = new PayoutAttemptResponse(2, "SAF_KE", "Safaricom", PayoutAttemptState.SETTLED,
                    "0", "Success", LocalDateTime.of(2026, 11, 20, 10, 0), LocalDateTime.of(2026, 11, 20, 10, 1), 1);
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.of(payout));
            when(attemptRepository.findAttemptResponsesByPayoutId(9L)).thenReturn(List.of(attempt));

            assertThat(service.listAttempts(publicId)).containsExactly(attempt);
        }
    }

    @Nested
    @DisplayName("A payout's provider callbacks are listed cross-merchant by its public ID, empty before any arrive, or 404 if unknown")
    class Callbacks {
        @Test
        void rejectsAnUnknownPublicId() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listCallbacks(publicId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsEmptyCallbacksForPayoutWithNoneYetReceived() {
            UUID publicId = UUID.randomUUID();
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(publicId);
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.of(payout));
            when(callbackRepository.findByPayoutIdOrderByIdAsc(9L)).thenReturn(List.of());

            assertThat(service.listCallbacks(publicId)).isEmpty();
        }

        @Test
        void mapsCallbackFields() {
            UUID publicId = UUID.randomUUID();
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(publicId);
            ProviderPayoutCallback callback = new ProviderPayoutCallback();
            callback.setMessageType("B2C_RESULT");
            callback.setProviderRequestId("req-1");
            callback.setProviderTransactionId("txn-1");
            callback.setResultCode("0");
            callback.setDecision("MATCHED");
            callback.setReasonCode("OK");
            callback.setCreatedAt(LocalDateTime.of(2026, 11, 20, 10, 0));
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.of(payout));
            when(callbackRepository.findByPayoutIdOrderByIdAsc(9L)).thenReturn(List.of(callback));

            List<PayoutCallbackResponse> result = service.listCallbacks(publicId);

            assertThat(result).singleElement().satisfies(c -> {
                assertThat(c.getMessageType()).isEqualTo("B2C_RESULT");
                assertThat(c.getProviderRequestId()).isEqualTo("req-1");
                assertThat(c.getProviderTransactionId()).isEqualTo("txn-1");
                assertThat(c.getResultCode()).isEqualTo("0");
                assertThat(c.getDecision()).isEqualTo("MATCHED");
                assertThat(c.getReasonCode()).isEqualTo("OK");
                assertThat(c.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 11, 20, 10, 0));
            });
        }
    }

    @Nested
    @DisplayName("A payout's charges are read cross-merchant by public ID, or 404 if no such payout exists")
    class Charges {
        @Test
        void rejectsAnUnknownPublicId() {
            UUID publicId = UUID.randomUUID();
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listCharges(publicId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsThePayoutsChargeLines() {
            UUID publicId = UUID.randomUUID();
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(publicId);
            PayoutChargeResponse charge = new PayoutChargeResponse("TRANSFER_FEE", "Transfer fee",
                    new BigDecimal("100.00"), new BigDecimal("5.00"), PaidBy.MERCHANT, "4010");
            when(payouts.findByPublicId(publicId)).thenReturn(Optional.of(payout));
            when(chargeRepository.findChargeResponsesByPayoutId(9L)).thenReturn(List.of(charge));

            assertThat(service.listCharges(publicId)).containsExactly(charge);
        }
    }

    @Nested
    @DisplayName("A merchant's payout accounts are read by merchant ID, not an organisation claim")
    class Accounts {
        @Test
        void readsTheAccountsByMerchantId() {
            MerchantPayoutAccountResponse account = new MerchantPayoutAccountResponse(31L, "MOBILE_WALLET", "600111",
                    "Acme B2C float", "KES", "SAF_KE", "Safaricom", "ACTIVE", "ACTIVE");
            when(lookups.listAccountsByMerchantId(5L)).thenReturn(List.of(account));

            assertThat(service.listAccounts(5L)).containsExactly(account);
        }

        @Test
        void readsTheSystemMerchantsAccounts() {
            MerchantPayoutAccountResponse account = new MerchantPayoutAccountResponse(32L, "BANK_ACCOUNT", "0100200300",
                    "I&M float", "KES", "IM_BANK", "I&M Bank", "ACTIVE", "ACTIVE");
            when(lookups.listSystemAccounts()).thenReturn(List.of(account));

            assertThat(service.listSystemAccounts()).containsExactly(account);
        }
    }
}
