package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.PayoutAccountStatus;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.Payout;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.shared.dto.ErrorCode;
import com.stride.shared.exception.PayoutRefusalException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class PayoutRequestServiceTest {
    private static final UUID PAYOUT_ID = UUID.randomUUID();

    private final MerchantRepository merchants = mock(MerchantRepository.class);

    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);

    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutDispatchService dispatch = mock(PayoutDispatchService.class);

    private final MerchantPayoutAccountRepository assignments = mock(MerchantPayoutAccountRepository.class);

    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);

    private final PayoutRequestService service = new PayoutRequestService(merchants, services, payouts, dispatch, assignments, accounts);

    /** Merchant 5 is assigned account 1 (identifier 600111) and account 3 (identifier 700333). */
    private void enabledWithTwoAssignedAccounts(String firstIdentifier, String secondIdentifier) {
        ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        MerchantService merchantService = new MerchantService();
        merchantService.setId(7L);
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setStatus(PayoutStatus.SUBMITTED);
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
        when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
        when(payouts.findByMerchantIdAndMerchantTransactionReference(5L, "merchant-1"))
                .thenReturn(Optional.empty(), Optional.of(payout));
        when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(1L), assignment(3L)));
        when(accounts.findAllById(List.of(1L, 3L)))
                .thenReturn(List.of(account(1L, firstIdentifier), account(3L, secondIdentifier)));
    }

    private MerchantPayoutAccount assignment(Long accountId) {
        MerchantPayoutAccount assignment = new MerchantPayoutAccount();
        assignment.setMerchantId(5L);
        assignment.setPayoutAccountId(accountId);
        return assignment;
    }

    private PayoutAccount account(Long id, String identifier) {
        PayoutAccount account = new PayoutAccount();
        account.setId(id);
        account.setIdentifier(identifier);
        return account;
    }

    private CreatePayoutRequest requestFor(String identifier) {
        CreatePayoutRequest request = request();
        request.setPayoutAccountIdentifier(identifier);
        return request;
    }

    private CreatePayoutRequest request() {
        CreatePayoutRequest request = new CreatePayoutRequest();
        request.setMerchantTransactionId("merchant-1");
        request.setServiceCode("payouts");
        request.setPayoutAccountIdentifier("700333");
        request.setRecipientIdentifier("0712345678");
        request.setAmount(new BigDecimal("100.00"));
        request.setCurrency("KES");
        request.setReference("invoice-1");
        request.setPayoutId(PAYOUT_ID);
        request.setQuotedCustomerCharges(new BigDecimal("5.00"));
        request.setQuotedMerchantCharges(new BigDecimal("2.00"));
        return request;
    }

    @Nested
    @DisplayName("A request from a known organisation is dispatched as an API payout; an unknown organisation or creation switched off is refused first")
    class Create {
        @Test
        void createsApiRequestForClaimedMerchant() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            MerchantService merchantService = new MerchantService();
            merchantService.setId(7L);
            Payout payout = new Payout();
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantTransactionReference("merchant-1");
            payout.setStatus(PayoutStatus.SUBMITTED);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(5L, "merchant-1"))
                    .thenReturn(Optional.empty(), Optional.of(payout));
            when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));

            var result = service.create(12L, request());

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().getMerchantId()).isEqualTo(5L);
            assertThat(captured.getValue().getMerchantServiceId()).isEqualTo(7L);
            assertThat(captured.getValue().getPayoutAccountId()).isEqualTo(3L);
            assertThat(captured.getValue().getChannel()).isEqualTo("API");
            assertThat(captured.getValue().getMethod()).isEqualTo("mpesa");
            assertThat(captured.getValue().getRecipientIdentifier()).isEqualTo("0712345678");
            assertThat(captured.getValue().getPayoutId()).isEqualTo(PAYOUT_ID);
            assertThat(captured.getValue().getQuotedCustomerCharges()).isEqualByComparingTo("5.00");
            assertThat(captured.getValue().getQuotedMerchantCharges()).isEqualByComparingTo("2.00");
            assertThat(captured.getValue().getType()).isEqualTo(PayoutType.PAYOUT);
            assertThat(result.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
        }

        @Test
        void createsRequestWithExplicitRefundType() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            MerchantService merchantService = new MerchantService();
            merchantService.setId(7L);
            Payout payout = new Payout();
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantTransactionReference("merchant-1");
            payout.setStatus(PayoutStatus.SUBMITTED);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(5L, "merchant-1"))
                    .thenReturn(Optional.empty(), Optional.of(payout));
            when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
            CreatePayoutRequest request = request();
            request.setType(PayoutType.REFUND);

            service.create(12L, request);

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().getType()).isEqualTo(PayoutType.REFUND);
        }

        @Test
        void rejectsUnknownOrganisationBeforeDispatch() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            assertThatThrownBy(() -> service.create(12L, request())).isInstanceOf(ResponseStatusException.class);
            verifyNoInteractions(dispatch);
        }

        @Test
        void rejectsANewRequestWhileMerchantCreationIsOffBeforeDispatch() {
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(5L, "merchant-1"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.create(12L, request()))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("503");
            verifyNoInteractions(services, assignments, accounts, dispatch);
        }

        @Test
        void thePlatformMerchantsOwnSwitchRefusesItsPayoutsWhileOtherMerchantsAreOn() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            ReflectionTestUtils.setField(service, "platformMerchantCreationEnabled", false);
            Merchant platformMerchant = new Merchant();
            platformMerchant.setId(9L);
            platformMerchant.setSystem(true);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(platformMerchant));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(9L, "merchant-1"))
                    .thenReturn(Optional.empty());
            CreatePayoutRequest request = request();
            request.setType(PayoutType.REVERSAL);
            request.setServiceCode(null);

            assertThatThrownBy(() -> service.create(null, request))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("503")
                    .hasMessageContaining("platform merchant payout creation is disabled");
            verifyNoInteractions(services, assignments, accounts, dispatch);
        }

        @Test
        void thePlatformMerchantIsNotHeldBackByTheMerchantSwitch() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", false);
            ReflectionTestUtils.setField(service, "platformMerchantCreationEnabled", true);
            Merchant platformMerchant = new Merchant();
            platformMerchant.setId(9L);
            platformMerchant.setSystem(true);
            MerchantService reversalService = new MerchantService();
            reversalService.setId(8L);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(platformMerchant));
            when(services.findByMerchantIdAndServiceCode(9L, "REVERSAL")).thenReturn(Optional.of(reversalService));
            when(assignments.findByMerchantId(9L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());
            CreatePayoutRequest request = request();
            request.setType(PayoutType.REVERSAL);
            request.setServiceCode(null);

            var result = service.quote(null, request);

            assertThat(result.getMerchantServiceId()).isEqualTo(8L);
        }

    }

    @Nested
    @DisplayName("quoteForMerchant runs the same checks and logic for a caller that already has the Merchant, e.g. the ops retry action")
    class MerchantEntryPoints {
        @Test
        void quoteForMerchantPricesWithoutAnOrganisationId() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            MerchantService merchantService = new MerchantService();
            merchantService.setId(7L);
            when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
            when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(new BigDecimal("5.00")).merchantCharges(new BigDecimal("2.00"))
                    .resolvedCharges(List.of()).build());

            ChargeCalculationResult result = service.quoteForMerchant(merchant, request());

            assertThat(result.getCustomerCharges()).isEqualByComparingTo("5.00");
            assertThat(result.getMerchantCharges()).isEqualByComparingTo("2.00");
            verifyNoInteractions(merchants);
        }
    }

    @Nested
    @DisplayName("A quote returns the IDs and total debit Finance holds")
    class Quote {
        @Test
        void quoteReturnsTheIdsAndTotalsFinanceHolds() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            merchant.setOrganisationId(12L);
            MerchantService merchantService = new MerchantService();
            merchantService.setId(7L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
            when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(new BigDecimal("5.00")).merchantCharges(new BigDecimal("2.00"))
                    .resolvedCharges(List.of()).build());

            var result = service.quote(12L, request());

            assertThat(result.getOrganisationId()).isEqualTo(12L);
            assertThat(result.getMerchantId()).isEqualTo(5L);
            assertThat(result.getMerchantServiceId()).isEqualTo(7L);
            assertThat(result.getPayoutAccountId()).isEqualTo(3L);
            assertThat(result.getTotalDebit()).isEqualTo(new BigDecimal("102.00"));
            assertThat(result.getRecipientAmount()).isEqualTo(new BigDecimal("95.00"));
            assertThat(result.getExistingPayoutId()).isNull();
        }

        @Test
        @DisplayName("names the merchant and the payout account for Finance's reports, the identifier when unnamed")
        void quoteNamesTheMerchantAndAccount() {
            ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            merchant.setOrganisationId(12L);
            merchant.setTradingName("Acme Stores");
            MerchantService merchantService = new MerchantService();
            merchantService.setId(7L);
            PayoutAccount named = account(3L, "700333");
            named.setName("Acme B2C");
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
            when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(named));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO).resolvedCharges(List.of()).build());

            when(accounts.findById(3L)).thenReturn(Optional.of(named));
            var result = service.quote(12L, request());
            assertThat(result.getMerchantName()).isEqualTo("Acme Stores");
            assertThat(result.getPayoutAccountName()).isEqualTo("Acme B2C");

            when(accounts.findById(3L)).thenReturn(Optional.of(account(3L, "700333")));
            assertThat(service.quote(12L, request()).getPayoutAccountName()).isEqualTo("700333");
        }
    }

    @Nested
    @DisplayName("Both charge flags on the request reach the dispatched event")
    class ChargeFlags {
        @Test
        void toEventCopiesBothFlagsIntoTheEventPassedToDispatch() {
            enabledWithTwoAssignedAccounts("600111", "700333");
            CreatePayoutRequest request = request();
            request.setApplySystemCharges(false);
            request.setApplyProviderCharges(false);

            service.create(12L, request);

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().isApplySystemCharges()).isFalse();
            assertThat(captured.getValue().isApplyProviderCharges()).isFalse();
        }
    }

    @Nested
    @DisplayName("A request with no merchant headers belongs to the system merchant, found by type; one with merchant headers needs a service code")
    class SystemPayouts {
        private final Merchant systemMerchant = new Merchant();
        private final MerchantService reversalService = new MerchantService();

        private void systemMerchantReady() {
            ReflectionTestUtils.setField(service, "platformMerchantCreationEnabled", true);
            systemMerchant.setId(9L);
            systemMerchant.setSystem(true);
            systemMerchant.setOrganisationId(77L);
            reversalService.setId(8L);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(systemMerchant));
            when(services.findByMerchantIdAndServiceCode(9L, "REVERSAL")).thenReturn(Optional.of(reversalService));
            when(assignments.findByMerchantId(9L)).thenReturn(List.of(assignment(3L)));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());
        }

        @Test
        void noMerchantHeadersResolvesTheSystemMerchantWhateverTheFlags() {
            systemMerchantReady();
            CreatePayoutRequest request = request();
            request.setApplySystemCharges(true);
            request.setType(PayoutType.REVERSAL);
            request.setServiceCode(null);

            var result = service.quote(null, request);

            verify(services).findByMerchantIdAndServiceCode(9L, "REVERSAL");
            assertThat(result.getMerchantId()).isEqualTo(9L);
            assertThat(result.getMerchantServiceId()).isEqualTo(8L);
            verify(merchants, never()).findByOrganisationId(any());
        }

        @Test
        void aSystemRefundUsesTheSystemRefundService() {
            systemMerchantReady();
            MerchantService refundService = new MerchantService();
            refundService.setId(10L);
            when(services.findByMerchantIdAndServiceCode(9L, "REFUND")).thenReturn(Optional.of(refundService));
            CreatePayoutRequest request = request();
            request.setType(PayoutType.REFUND);
            request.setServiceCode(null);

            var result = service.quote(null, request);

            verify(services).findByMerchantIdAndServiceCode(9L, "REFUND");
            assertThat(result.getMerchantServiceId()).isEqualTo(10L);
        }

        @Test
        void aSystemQuoteReportsTheSystemMerchantsOrganisation() {
            systemMerchantReady();
            CreatePayoutRequest request = request();
            request.setType(PayoutType.REVERSAL);
            request.setServiceCode(null);

            var result = service.quote(null, request);

            assertThat(result.getOrganisationId()).isEqualTo(systemMerchant.getOrganisationId()).isEqualTo(77L);
        }

        @Test
        void merchantHeadersWithSystemChargesOffAreAllowed() {
            enabledWithTwoAssignedAccounts("600111", "700333");
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());
            CreatePayoutRequest request = request();
            request.setApplySystemCharges(false);

            service.quote(12L, request);

            verify(merchants).findByOrganisationId(12L);
            verify(merchants, never()).findBySystemTrue();
        }

        @Test
        void aMerchantRequestStillNeedsAServiceCode() {
            CreatePayoutRequest request = request();
            request.setServiceCode(null);

            assertThatThrownBy(() -> service.create(12L, request))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("serviceCode is required")
                    .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            verifyNoInteractions(dispatch);
        }

        @Test
        void aSystemRequestThatIsNeitherARefundNorAReversalIs400AndSavesNothing() {
            CreatePayoutRequest payout = request();
            payout.setType(PayoutType.PAYOUT);
            CreatePayoutRequest untyped = request();
            untyped.setType(null);

            for (CreatePayoutRequest request : List.of(payout, untyped)) {
                assertThatThrownBy(() -> service.create(null, request))
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("must have type REFUND, REVERSAL or PLATFORM_PAYMENT")
                        .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
                assertThatThrownBy(() -> service.quote(null, request))
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("must have type REFUND, REVERSAL or PLATFORM_PAYMENT")
                        .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            }
            verifyNoInteractions(dispatch, payouts);
        }

        @Test
        void noSystemMerchantIs409() {
            when(merchants.findBySystemTrue()).thenReturn(Optional.empty());
            CreatePayoutRequest request = request();
            request.setType(PayoutType.REVERSAL);

            assertThatThrownBy(() -> service.quote(null, request))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("system merchant not configured")
                    .extracting("statusCode").isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        void aMerchantMayUseASuspenseCaseReference() {
            enabledWithTwoAssignedAccounts("600111", "700333");
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());
            CreatePayoutRequest request = request();
            request.setMerchantTransactionId("suspense_case:abc");

            service.quote(12L, request);

            verify(dispatch).quote(any());
        }
    }

    @Nested
    @DisplayName("A system refund without a payout account identifier uses the system merchant's single active B2C account; every other request without one is a 400")
    class SystemRefundAccount {
        private final Merchant systemMerchant = new Merchant();

        private void systemMerchantWith(MerchantPayoutAccount... systemAssignments) {
            ReflectionTestUtils.setField(service, "platformMerchantCreationEnabled", true);
            systemMerchant.setId(9L);
            systemMerchant.setSystem(true);
            MerchantService refundService = new MerchantService();
            refundService.setId(10L);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(systemMerchant));
            when(services.findByMerchantIdAndServiceCode(9L, "REFUND")).thenReturn(Optional.of(refundService));
            when(services.findByMerchantIdAndServiceCode(9L, "REVERSAL")).thenReturn(Optional.of(refundService));
            when(assignments.findByMerchantId(9L)).thenReturn(List.of(systemAssignments));
        }

        private MerchantPayoutAccount activeAssignment(Long accountId) {
            MerchantPayoutAccount assignment = assignment(accountId);
            assignment.setMerchantId(9L);
            assignment.setStatus(ActiveStatus.ACTIVE);
            return assignment;
        }

        private PayoutAccount typedAccount(Long id, String type, PayoutAccountStatus status) {
            PayoutAccount account = account(id, "60011" + id);
            account.setAccountType(type);
            account.setStatus(status);
            return account;
        }

        private CreatePayoutRequest refundWithNoIdentifier() {
            CreatePayoutRequest request = requestFor(null);
            request.setType(PayoutType.REFUND);
            request.setServiceCode(null);
            return request;
        }

        @Test
        void aSystemRefundWithNoIdentifierUsesTheSystemMerchantsOneB2cAccount() {
            systemMerchantWith(activeAssignment(1L), activeAssignment(2L));
            when(accounts.findAllById(List.of(1L, 2L))).thenReturn(List.of(
                    typedAccount(1L, "B2C_SHORTCODE", PayoutAccountStatus.ACTIVE), typedAccount(2L, "BANK_ACCOUNT", PayoutAccountStatus.ACTIVE)));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());

            var result = service.quote(null, refundWithNoIdentifier());

            assertThat(result.getPayoutAccountId()).isEqualTo(1L);
        }

        @Test
        void noneOrSeveralB2cAccountsIs409() {
            systemMerchantWith(activeAssignment(1L), activeAssignment(2L));
            when(accounts.findAllById(List.of(1L, 2L))).thenReturn(List.of(
                    typedAccount(1L, "B2C_SHORTCODE", PayoutAccountStatus.ACTIVE), typedAccount(2L, "B2C_SHORTCODE", PayoutAccountStatus.ACTIVE)));

            assertThatThrownBy(() -> service.create(null, refundWithNoIdentifier()))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("system refund account not configured")
                    .extracting("statusCode").isEqualTo(HttpStatus.CONFLICT);

            when(accounts.findAllById(List.of(1L, 2L))).thenReturn(List.of(
                    typedAccount(1L, "B2C_SHORTCODE", PayoutAccountStatus.INACTIVE), typedAccount(2L, "BANK_ACCOUNT", PayoutAccountStatus.ACTIVE)));

            assertThatThrownBy(() -> service.create(null, refundWithNoIdentifier()))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("system refund account not configured")
                    .extracting("statusCode").isEqualTo(HttpStatus.CONFLICT);
            verifyNoInteractions(dispatch);
            verify(payouts, never()).save(any());
        }

        @Test
        void aSystemMerchantWithNoAssignmentsIs409() {
            systemMerchantWith();

            assertThatThrownBy(() -> service.create(null, refundWithNoIdentifier()))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("system refund account not configured")
                    .extracting("statusCode").isEqualTo(HttpStatus.CONFLICT);
            verifyNoInteractions(dispatch);
        }

        @Test
        void anInactiveAssignmentToAnActiveB2cAccountIsNotPicked() {
            MerchantPayoutAccount inactive = activeAssignment(1L);
            inactive.setStatus(ActiveStatus.INACTIVE);
            systemMerchantWith(inactive);
            when(accounts.findAllById(List.of())).thenReturn(List.of());

            assertThatThrownBy(() -> service.create(null, refundWithNoIdentifier()))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("system refund account not configured")
                    .extracting("statusCode").isEqualTo(HttpStatus.CONFLICT);
            verifyNoInteractions(dispatch);
        }

        @Test
        void aReplayOfASavedSystemRefundKeepsTheStoredAccountEvenIfAssignmentsNowGive409() {
            systemMerchantWith(activeAssignment(1L), activeAssignment(2L));
            when(accounts.findAllById(List.of(1L, 2L))).thenReturn(List.of(
                    typedAccount(1L, "B2C_SHORTCODE", PayoutAccountStatus.ACTIVE), typedAccount(2L, "B2C_SHORTCODE", PayoutAccountStatus.ACTIVE)));
            Payout stored = new Payout();
            stored.setPublicId(UUID.randomUUID());
            stored.setStatus(PayoutStatus.SUBMITTED);
            stored.setMerchantServiceId(10L);
            stored.setPayoutAccountId(5L);
            MerchantService refundService = new MerchantService();
            refundService.setId(10L);
            refundService.setServiceCode("REFUND");
            when(services.findById(10L)).thenReturn(Optional.of(refundService));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(9L, "merchant-1"))
                    .thenReturn(Optional.of(stored));

            service.create(null, refundWithNoIdentifier());

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().getPayoutAccountId()).isEqualTo(5L);
            assertThat(captured.getValue().getMerchantServiceId()).isEqualTo(10L);
        }

        @Test
        void aMerchantRequestWithNoIdentifierIs400() {
            enabledWithTwoAssignedAccounts("600111", "700333");
            CreatePayoutRequest request = refundWithNoIdentifier();
            request.setServiceCode("payouts");

            assertThatThrownBy(() -> service.create(12L, request))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("payoutAccountIdentifier is required")
                    .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            verifyNoInteractions(dispatch);
        }

        @Test
        void aSystemReversalStillNeedsTheIdentifier() {
            systemMerchantWith(activeAssignment(1L));
            CreatePayoutRequest request = requestFor("   ");
            request.setType(PayoutType.REVERSAL);
            request.setServiceCode(null);

            assertThatThrownBy(() -> service.create(null, request))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("payoutAccountIdentifier is required")
                    .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            verifyNoInteractions(dispatch);
        }
    }

    @Nested
    @DisplayName("A system platform payment resolves the system merchant's PLATFORM_PAYMENT service and leaves from the account it names, among the system merchant's own assignments")
    class SystemPlatformPayment {
        private final Merchant systemMerchant = new Merchant();
        private final MerchantService platformService = new MerchantService();

        private void systemMerchantWithPlatformService(boolean configured) {
            ReflectionTestUtils.setField(service, "platformMerchantCreationEnabled", true);
            systemMerchant.setId(9L);
            systemMerchant.setSystem(true);
            platformService.setId(11L);
            when(merchants.findBySystemTrue()).thenReturn(Optional.of(systemMerchant));
            when(services.findByMerchantIdAndServiceCode(9L, "PLATFORM_PAYMENT"))
                    .thenReturn(configured ? Optional.of(platformService) : Optional.empty());
            MerchantPayoutAccount assigned = assignment(3L);
            assigned.setMerchantId(9L);
            when(assignments.findByMerchantId(9L)).thenReturn(List.of(assigned));
            when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
            when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(new BigDecimal("15.00"))
                    .resolvedCharges(List.of()).build());
        }

        private CreatePayoutRequest platformPayment(String identifier) {
            CreatePayoutRequest request = requestFor(identifier);
            request.setType(PayoutType.PLATFORM_PAYMENT);
            request.setServiceCode(null);
            request.setApplySystemCharges(false);
            request.setApplyProviderCharges(true);
            return request;
        }

        @Test
        void quoteUsesTheSystemPlatformPaymentServiceAndTheNamedAccount() {
            systemMerchantWithPlatformService(true);

            var result = service.quote(null, platformPayment("700333"));

            verify(services).findByMerchantIdAndServiceCode(9L, "PLATFORM_PAYMENT");
            assertThat(result.getMerchantServiceId()).isEqualTo(11L);
            assertThat(result.getPayoutAccountId()).isEqualTo(3L);
            assertThat(result.getMerchantCharges()).isEqualByComparingTo("15.00");
        }

        @Test
        void createDispatchesThePlatformPaymentTypeAndBothChargeFlags() {
            systemMerchantWithPlatformService(true);
            Payout saved = new Payout();
            saved.setPublicId(UUID.randomUUID());
            saved.setStatus(PayoutStatus.SUBMITTED);
            when(payouts.findByMerchantIdAndMerchantTransactionReference(9L, "merchant-1"))
                    .thenReturn(Optional.empty(), Optional.of(saved));

            service.create(null, platformPayment("700333"));

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().getType()).isEqualTo(PayoutType.PLATFORM_PAYMENT);
            assertThat(captured.getValue().getMerchantServiceId()).isEqualTo(11L);
            assertThat(captured.getValue().isApplySystemCharges()).isFalse();
            assertThat(captured.getValue().isApplyProviderCharges()).isTrue();
        }

        @Test
        void aServiceNotConfiguredForTheSystemMerchantIsRefusedAsAnUnknownService() {
            systemMerchantWithPlatformService(false);

            assertThatThrownBy(() -> service.quote(null, platformPayment("700333")))
                    .isInstanceOf(PayoutRefusalException.class)
                    .hasMessageContaining("unknown payout service")
                    .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            assertThatThrownBy(() -> service.quote(null, platformPayment("700333")))
                    .extracting("errorCode").isEqualTo(ErrorCode.UNKNOWN_PAYOUT_SERVICE);
            verifyNoInteractions(dispatch);
        }

        @Test
        void anIdentifierTheSystemMerchantDoesNotHaveAssignedIsRefused() {
            systemMerchantWithPlatformService(true);

            assertThatThrownBy(() -> service.quote(null, platformPayment("999999")))
                    .isInstanceOf(PayoutRefusalException.class)
                    .hasMessageContaining("unknown payout account")
                    .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            assertThatThrownBy(() -> service.quote(null, platformPayment("999999")))
                    .extracting("errorCode").isEqualTo(ErrorCode.UNKNOWN_PAYOUT_ACCOUNT);
            verifyNoInteractions(dispatch);
        }

        @Test
        void noIdentifierIsRefusedAndNeverFallsBackToTheRefundAccount() {
            systemMerchantWithPlatformService(true);

            assertThatThrownBy(() -> service.quote(null, platformPayment(null)))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("payoutAccountIdentifier is required")
                    .extracting("statusCode").isEqualTo(HttpStatus.BAD_REQUEST);
            verifyNoInteractions(dispatch);
        }
    }

    @Nested
    @DisplayName("The payout account identifier resolves only among the merchant's own assignments, never another's and never by guessing between two")
    class PayoutAccountResolution {
        @Test
        void resolvesPayoutAccountIdentifierAgainstTheMerchantsOwnAssignments() {
            enabledWithTwoAssignedAccounts("600111", "700333");

            service.create(12L, requestFor(" 700333 "));

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().getPayoutAccountId()).isEqualTo(3L);
        }

        @Test
        void rejectsIdentifierThatIsNotAssignedToTheMerchant() {
            enabledWithTwoAssignedAccounts("600111", "700333");

            assertThatThrownBy(() -> service.create(12L, requestFor("999999")))
                    .isInstanceOf(PayoutRefusalException.class).hasMessageContaining("400");
            assertThatThrownBy(() -> service.create(12L, requestFor("999999")))
                    .extracting("errorCode").isEqualTo(ErrorCode.UNKNOWN_PAYOUT_ACCOUNT);
            verifyNoInteractions(dispatch);
        }

        @Test
        void neverGuessesBetweenTwoAssignedAccountsSharingAnIdentifier() {
            enabledWithTwoAssignedAccounts("600111", "600111");

            assertThatThrownBy(() -> service.create(12L, requestFor("600111")))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
            verifyNoInteractions(dispatch);
        }
    }
}
