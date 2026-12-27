package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.MerchantServiceResponse;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.dto.PayoutFilterDto;
import com.stride.payout.dto.PayoutLookupNames;
import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.MerchantServiceStatus;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutAccountStatus;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Currency;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.PaymentProvider;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PaymentProviderRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.shared.dto.PageResponse;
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
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class PayoutLookupServiceTest {
    private final MerchantRepository merchants = mock(MerchantRepository.class);

    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutAttemptRepository attemptRepository = mock(PayoutAttemptRepository.class);

    private final PayoutChargeRepository chargeRepository = mock(PayoutChargeRepository.class);

    private final MerchantPayoutAccountRepository assignmentRepository = mock(MerchantPayoutAccountRepository.class);

    private final PayoutAccountRepository payoutAccountRepository = mock(PayoutAccountRepository.class);

    private final CurrencyRepository currencyRepository = mock(CurrencyRepository.class);

    private final PaymentProviderRepository paymentProviderRepository = mock(PaymentProviderRepository.class);

    private final ProviderPayoutCallbackRepository callbackRepository = mock(ProviderPayoutCallbackRepository.class);

    private final MerchantServiceRepository merchantServiceRepository = mock(MerchantServiceRepository.class);

    private final PayoutLookupService service = new PayoutLookupService(
            merchants, payouts, attemptRepository, chargeRepository, assignmentRepository,
            payoutAccountRepository, currencyRepository, paymentProviderRepository, callbackRepository,
            merchantServiceRepository);

    private static PayoutLookupNames lookupNames(Long payoutId) {
        return new PayoutLookupNames(payoutId, "Acme Water", "ACME01", "payouts", "600111", "Acme B2C float", "Safaricom");
    }

    private static void assertDisplayNames(PayoutSummaryResponse result) {
        assertThat(result.getMerchantTradingName()).isEqualTo("Acme Water");
        assertThat(result.getMerchantCode()).isEqualTo("ACME01");
        assertThat(result.getServiceCode()).isEqualTo("payouts");
        assertThat(result.getPayoutAccountIdentifier()).isEqualTo("600111");
        assertThat(result.getPayoutAccountName()).isEqualTo("Acme B2C float");
        assertThat(result.getProviderName()).isEqualTo("Safaricom");
    }

    @Nested
    @DisplayName("A merchant sees only its own payouts, in full or as a filtered page; another merchant's payout is 404")
    class Payouts {
        @Test
        void readsOnlyPayoutsOwnedByClaimedMerchant() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            UUID payoutId = UUID.randomUUID();
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payoutId, 5L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getPayout(12L, payoutId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsFullSummaryForOwnedPayout() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantTransactionReference("merchant-1");
            payout.setStatus(PayoutStatus.SUCCESS);
            payout.setDestinationType("MOBILE_WALLET");
            payout.setDestinationAccount("0712345678");
            payout.setVerifiedName("JOHN DOE");
            payout.setPayoutAccountId(3L);
            payout.setMerchantServiceId(7L);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setCurrency("KES");
            payout.setCustomerCharges(BigDecimal.ZERO);
            payout.setMerchantCharges(new BigDecimal("5.00"));
            payout.setCreatedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));

            when(payouts.findLookupNamesByIds(List.of(9L))).thenReturn(List.of(lookupNames(9L)));

            PayoutSummaryResponse result = service.getPayout(12L, payout.getPublicId());

            assertDisplayNames(result);
            assertThat(result.getMerchantTransactionId()).isEqualTo("merchant-1");
            assertThat(result.getDestinationAccount()).isEqualTo("0712345678");
            assertThat(result.getVerifiedName()).isEqualTo("JOHN DOE");
            assertThat(result.getMerchantCharges()).isEqualTo(new BigDecimal("5.00"));
            assertThat(result.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 9, 0));
        }

        @Test
        void carriesTheMerchantTypedRecipientNameWhenGiven() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(10L);
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantTransactionReference("merchant-2");
            payout.setStatus(PayoutStatus.PENDING);
            payout.setRecipientName("Acme Suppliers Ltd");
            payout.setAmount(new BigDecimal("50.00"));
            payout.setCurrency("KES");
            payout.setCustomerCharges(BigDecimal.ZERO);
            payout.setMerchantCharges(BigDecimal.ZERO);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(payouts.findLookupNamesByIds(List.of(10L))).thenReturn(List.of());

            PayoutSummaryResponse result = service.getPayout(12L, payout.getPublicId());

            assertThat(result.getRecipientName()).isEqualTo("Acme Suppliers Ltd");
            assertThat(result.getVerifiedName()).isNull();
        }

        @Test
        void listsOnlyOwnedPayoutsWithPagination() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantTransactionReference("merchant-1");
            payout.setStatus(PayoutStatus.SUCCESS);
            when(payouts.findWithFilters(eq(5L), any(), any(), any(), any(), any(), any()))
                    .thenReturn(new PageImpl<>(List.of(payout), PageRequest.of(0, 20), 1));
            when(payouts.findLookupNamesByIds(List.of(9L))).thenReturn(List.of(lookupNames(9L)));

            PageResponse<PayoutSummaryResponse> result = service.listPayouts(12L, new PayoutFilterDto());

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getTotalElements()).isEqualTo(1);
            assertDisplayNames(result.getContent().get(0));
            verify(payouts, times(1)).findLookupNamesByIds(any());
        }

        @Test
        void filterFieldMatchesTheExistingResponseFieldName() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findWithFilters(any(), any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutFilterDto filters = new PayoutFilterDto();
            filters.setMerchantTransactionId("merchant-1");

            service.listPayouts(12L, filters);

            ArgumentCaptor<PayoutFilterDto> captured = ArgumentCaptor.forClass(PayoutFilterDto.class);
            verify(payouts).findWithFilters(any(), captured.capture(), any(), any(), any(), any(), any());
            assertThat(captured.getValue().getMerchantTransactionId()).isEqualTo("merchant-1");
        }

        @Test
        void destinationAccountFilterMatchesTheExistingResponseFieldName() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findWithFilters(any(), any(), any(), any(), any(), any(), any())).thenReturn(Page.empty());
            PayoutFilterDto filters = new PayoutFilterDto();
            filters.setDestinationAccount("254710330334");

            service.listPayouts(12L, filters);

            ArgumentCaptor<PayoutFilterDto> captured = ArgumentCaptor.forClass(PayoutFilterDto.class);
            verify(payouts).findWithFilters(any(), captured.capture(), any(), any(), any(), any(), any());
            assertThat(captured.getValue().getDestinationAccount()).isEqualTo("254710330334");
        }

        @Test
        void convertsDateOnlyFiltersToInclusiveDayBounds() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            PayoutFilterDto filters = new PayoutFilterDto();
            filters.setSubmittedTo(LocalDate.of(2026, 11, 20));
            when(payouts.findWithFilters(any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(Page.empty());

            service.listPayouts(12L, filters);

            ArgumentCaptor<LocalDateTime> submittedTo = ArgumentCaptor.forClass(LocalDateTime.class);
            verify(payouts).findWithFilters(any(), any(), any(), submittedTo.capture(), any(), any(), any());
            assertThat(submittedTo.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 21, 0, 0));
        }
    }

    @Nested
    @DisplayName("Finance's system caller reads a payout by id only when it belongs to the system merchant; another merchant's payout is 403, a missing one 404")
    class SystemPayouts {
        private final Merchant systemMerchant = new Merchant();

        private Payout payoutOf(long merchantId) {
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantId(merchantId);
            payout.setMerchantTransactionReference("refund_hold:41");
            payout.setStatus(PayoutStatus.PENDING);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setCurrency("KES");
            payout.setCustomerCharges(BigDecimal.ZERO);
            payout.setMerchantCharges(BigDecimal.ZERO);
            return payout;
        }

        private void systemMerchantIs(long id) {
            systemMerchant.setId(id);
            systemMerchant.setSystem(true);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(systemMerchant));
        }

        @Test
        void aSystemMerchantPayoutIsReturned() {
            systemMerchantIs(4L);
            Payout payout = payoutOf(4L);
            when(payouts.findByPublicId(payout.getPublicId())).thenReturn(Optional.of(payout));
            when(payouts.findLookupNamesByIds(List.of(9L))).thenReturn(List.of(lookupNames(9L)));

            PayoutSummaryResponse result = service.getSystemPayout(payout.getPublicId());

            assertThat(result.getPayoutId()).isEqualTo(payout.getPublicId());
            assertThat(result.getMerchantTransactionId()).isEqualTo("refund_hold:41");
            verify(merchants, never()).findByOrganisationId(any());
        }

        @Test
        void anotherMerchantsPayoutIsForbidden() {
            systemMerchantIs(4L);
            Payout payout = payoutOf(5L);
            when(payouts.findByPublicId(payout.getPublicId())).thenReturn(Optional.of(payout));

            assertThatThrownBy(() -> service.getSystemPayout(payout.getPublicId()))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting("statusCode").isEqualTo(HttpStatus.FORBIDDEN);
        }

        @Test
        void aPayoutNeverSavedIsNotFound() {
            systemMerchantIs(4L);
            UUID payoutId = UUID.randomUUID();
            when(payouts.findByPublicId(payoutId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getSystemPayout(payoutId))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting("statusCode").isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        void noSystemMerchantIsForbiddenNotNotFound() {
            when(merchants.findBySystemTrue()).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getSystemPayout(UUID.randomUUID()))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting("statusCode").isEqualTo(HttpStatus.FORBIDDEN);
            verify(payouts, never()).findByPublicId(any());
        }
    }

    @Nested
    @DisplayName("A payout's attempts are listed only for its owner, empty before dispatch, with their fields mapped")
    class Attempts {
        @Test
        void rejectsAttemptsForUnownedPayout() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            UUID payoutId = UUID.randomUUID();
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payoutId, 5L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listAttempts(12L, payoutId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsEmptyAttemptsForPayoutNotYetDispatched() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(attemptRepository.findAttemptResponsesByPayoutId(9L)).thenReturn(List.of());

            assertThat(service.listAttempts(12L, payout.getPublicId())).isEmpty();
        }

        @Test
        void mapsAttemptFields() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            PayoutAttemptResponse attempt = new PayoutAttemptResponse(2, "SAF_KE", "Safaricom", PayoutAttemptState.SETTLED,
                    "0", "Success", LocalDateTime.of(2026, 11, 20, 10, 0), LocalDateTime.of(2026, 11, 20, 10, 1), 1);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(attemptRepository.findAttemptResponsesByPayoutId(9L)).thenReturn(List.of(attempt));

            List<PayoutAttemptResponse> result = service.listAttempts(12L, payout.getPublicId());

            assertThat(result).singleElement().satisfies(a -> {
                assertThat(a.getAttemptNumber()).isEqualTo(2);
                assertThat(a.getProviderCode()).isEqualTo("SAF_KE");
                assertThat(a.getProviderName()).isEqualTo("Safaricom");
                assertThat(a.getState()).isEqualTo(PayoutAttemptState.SETTLED);
                assertThat(a.getResponseCode()).isEqualTo("0");
                assertThat(a.getResponseDescription()).isEqualTo("Success");
                assertThat(a.getStartedAt()).isEqualTo(LocalDateTime.of(2026, 11, 20, 10, 0));
                assertThat(a.getRespondedAt()).isEqualTo(LocalDateTime.of(2026, 11, 20, 10, 1));
                assertThat(a.getTryCount()).isEqualTo(1);
            });
        }
    }

    @Nested
    @DisplayName("A payout's charge lines are listed only for its owner, empty when it has none, with their fields mapped")
    class Charges {
        @Test
        void rejectsChargesForUnownedPayout() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            UUID payoutId = UUID.randomUUID();
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payoutId, 5L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listCharges(12L, payoutId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsEmptyChargesForPayoutWithNoFeeLines() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(chargeRepository.findChargeResponsesByPayoutId(9L)).thenReturn(List.of());

            assertThat(service.listCharges(12L, payout.getPublicId())).isEmpty();
        }

        @Test
        void mapsChargeFields() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            PayoutChargeResponse charge = new PayoutChargeResponse("PAYOUT_FEE", "Payout fee", new BigDecimal("100.00"),
                    new BigDecimal("5.00"), PaidBy.MERCHANT, "4000-FEES");
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(chargeRepository.findChargeResponsesByPayoutId(9L)).thenReturn(List.of(charge));

            List<PayoutChargeResponse> result = service.listCharges(12L, payout.getPublicId());

            assertThat(result).singleElement().satisfies(c -> {
                assertThat(c.getChargeTypeCode()).isEqualTo("PAYOUT_FEE");
                assertThat(c.getChargeTypeName()).isEqualTo("Payout fee");
                assertThat(c.getBaseAmount()).isEqualTo(new BigDecimal("100.00"));
                assertThat(c.getAmount()).isEqualTo(new BigDecimal("5.00"));
                assertThat(c.getPaidBy()).isEqualTo(PaidBy.MERCHANT);
                assertThat(c.getLedgerAccountCode()).isEqualTo("4000-FEES");
            });
        }
    }

    @Nested
    @DisplayName("A merchant's payout accounts join assignment, account, currency and provider, and are empty without assignments")
    class Accounts {
        @Test
        void returnsEmptyAccountsForMerchantWithNoAssignments() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(assignmentRepository.findByMerchantId(5L)).thenReturn(List.of());

            assertThat(service.listAccounts(12L)).isEmpty();
        }

        @Test
        void joinsAssignmentAccountCurrencyAndProvider() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            MerchantPayoutAccount assignment = new MerchantPayoutAccount();
            assignment.setPayoutAccountId(3L);
            assignment.setStatus(ActiveStatus.ACTIVE);
            PayoutAccount account = new PayoutAccount();
            account.setId(3L);
            account.setAccountType("MOBILE_WALLET");
            account.setIdentifier("0712345678");
            account.setName("Safaricom float");
            account.setCurrencyId((short) 1);
            account.setPaymentProviderId(9L);
            account.setStatus(PayoutAccountStatus.ACTIVE);
            Currency currency = new Currency();
            currency.setId((short) 1);
            currency.setCurrencyCode("KES");
            PaymentProvider provider = new PaymentProvider();
            provider.setId(9L);
            provider.setCode("SAF_KE");
            provider.setName("Safaricom");
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(assignmentRepository.findByMerchantId(5L)).thenReturn(List.of(assignment));
            when(payoutAccountRepository.findAllById(List.of(3L))).thenReturn(List.of(account));
            when(currencyRepository.findAllById(List.of((short) 1))).thenReturn(List.of(currency));
            when(paymentProviderRepository.findAllById(List.of(9L))).thenReturn(List.of(provider));

            List<MerchantPayoutAccountResponse> result = service.listAccounts(12L);

            assertThat(result).singleElement().satisfies(a -> {
                assertThat(a.getIdentifier()).isEqualTo("0712345678");
                assertThat(a.getCurrencyCode()).isEqualTo("KES");
                assertThat(a.getProviderCode()).isEqualTo("SAF_KE");
                assertThat(a.getAssignmentStatus()).isEqualTo("ACTIVE");
            });
        }
    }

    @Nested
    @DisplayName("A merchant's payout services, ordered by service code, empty when it has none configured")
    class Services {
        @Test
        void returnsEmptyServicesForMerchantWithNoneConfigured() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(merchantServiceRepository.findByMerchantIdOrderByServiceCodeAsc(5L)).thenReturn(List.of());

            assertThat(service.listServices(12L)).isEmpty();
        }

        @Test
        void mapsServiceFields() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            MerchantService payoutsService = new MerchantService();
            payoutsService.setServiceCode("PAYOUTS");
            payoutsService.setMinAmount(new BigDecimal("1.00"));
            payoutsService.setMaxAmount(new BigDecimal("500000.00"));
            payoutsService.setStatus(MerchantServiceStatus.ACTIVE);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(merchantServiceRepository.findByMerchantIdOrderByServiceCodeAsc(5L))
                    .thenReturn(List.of(payoutsService));

            List<MerchantServiceResponse> result = service.listServices(12L);

            assertThat(result).singleElement().satisfies(s -> {
                assertThat(s.getServiceCode()).isEqualTo("PAYOUTS");
                assertThat(s.getMinAmount()).isEqualByComparingTo(new BigDecimal("1.00"));
                assertThat(s.getMaxAmount()).isEqualByComparingTo(new BigDecimal("500000.00"));
                assertThat(s.getStatus()).isEqualTo("ACTIVE");
            });
        }

        @Test
        void rejectsAnUnknownOrganisation() {
            when(merchants.findByOrganisationId(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listServices(99L)).isInstanceOf(ResponseStatusException.class);
            verify(merchantServiceRepository, never()).findByMerchantIdOrderByServiceCodeAsc(any());
        }
    }

    @Nested
    @DisplayName("Ops reads a merchant's payout accounts by merchant ID, or 404 for an unknown merchant")
    class AccountsByMerchantId {
        @Test
        void readsTheMerchantById() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findById(5L)).thenReturn(Optional.of(merchant));
            when(assignmentRepository.findByMerchantId(5L)).thenReturn(List.of());

            assertThat(service.listAccountsByMerchantId(5L)).isEmpty();
            verify(merchants, never()).findByOrganisationId(any());
        }

        @Test
        void readsTheSystemMerchantsAccounts() {
            Merchant system = new Merchant();
            system.setId(9L);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(system));
            when(assignmentRepository.findByMerchantId(9L)).thenReturn(List.of());

            assertThat(service.listSystemAccounts()).isEmpty();
            verify(assignmentRepository).findByMerchantId(9L);
        }

        @Test
        void refusesTheSystemAccountsWhenNoSystemMerchantIsConfigured() {
            when(merchants.findBySystemTrue()).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listSystemAccounts())
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void rejectsAnUnknownMerchant() {
            when(merchants.findById(404L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listAccountsByMerchantId(404L))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }
    }

    @Nested
    @DisplayName("A payout's provider callbacks are listed only for its owner, empty before any arrive, with their fields mapped")
    class Callbacks {
        @Test
        void rejectsCallbacksForUnownedPayout() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            UUID payoutId = UUID.randomUUID();
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payoutId, 5L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.listCallbacks(12L, payoutId))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        }

        @Test
        void returnsEmptyCallbacksForPayoutWithNoneYetReceived() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(callbackRepository.findByPayoutIdOrderByIdAsc(9L)).thenReturn(List.of());

            assertThat(service.listCallbacks(12L, payout.getPublicId())).isEmpty();
        }

        @Test
        void mapsCallbackFields() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            ProviderPayoutCallback callback = new ProviderPayoutCallback();
            callback.setMessageType("B2C_RESULT");
            callback.setProviderRequestId("req-1");
            callback.setProviderTransactionId("txn-1");
            callback.setResultCode("0");
            callback.setDecision("MATCHED");
            callback.setReasonCode("OK");
            callback.setCreatedAt(LocalDateTime.of(2026, 11, 20, 10, 0));
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));
            when(callbackRepository.findByPayoutIdOrderByIdAsc(9L)).thenReturn(List.of(callback));

            List<PayoutCallbackResponse> result = service.listCallbacks(12L, payout.getPublicId());

            assertThat(result).singleElement().satisfies(c -> {
                assertThat(c.getMessageType()).isEqualTo("B2C_RESULT");
                assertThat(c.getProviderRequestId()).isEqualTo("req-1");
                assertThat(c.getProviderTransactionId()).isEqualTo("txn-1");
                assertThat(c.getResultCode()).isEqualTo("0");
                assertThat(c.getDecision()).isEqualTo("MATCHED");
                assertThat(c.getReasonCode()).isEqualTo("OK");
                assertThat(c.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 11, 20, 10, 0));
            });
            assertThat(PayoutCallbackResponse.class.getDeclaredMethods())
                    .extracting(java.lang.reflect.Method::getName)
                    .doesNotContain("getPayload", "getPayloadSha256");
        }
    }
}
