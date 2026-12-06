package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.CreatePayoutRequest;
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
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

class PayoutRequestServiceTest {
    private static final UUID PAYOUT_ID = UUID.randomUUID();

    private final MerchantRepository merchants = mock(MerchantRepository.class);

    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);

    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutDispatchService dispatch = mock(PayoutDispatchService.class);

    private final MerchantPayoutAccountRepository assignments = mock(MerchantPayoutAccountRepository.class);

    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);

    private final PayoutRequestService service =
            new PayoutRequestService(merchants, services, payouts, dispatch, assignments, accounts);

    /** Merchant 5 is assigned account 1 (identifier 600111) and account 3 (identifier 700333). */
    private void enabledWithTwoAssignedAccounts(String firstIdentifier, String secondIdentifier) {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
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

    /** Merchant 5 belongs to organisation 12, with service "payouts" and account 3 (identifier 700333). */
    private Merchant platformReadyMerchant(String merchantTransactionId) {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        merchant.setOrganisationId(12L);
        MerchantService merchantService = new MerchantService();
        merchantService.setId(7L);
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setStatus(PayoutStatus.SUBMITTED);
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
        when(services.findByMerchantIdAndServiceCode(5L, "payouts")).thenReturn(Optional.of(merchantService));
        when(payouts.findByMerchantIdAndMerchantTransactionReference(5L, merchantTransactionId))
                .thenReturn(Optional.empty(), Optional.of(payout));
        when(assignments.findByMerchantId(5L)).thenReturn(List.of(assignment(3L)));
        when(accounts.findAllById(List.of(3L))).thenReturn(List.of(account(3L, "700333")));
        when(dispatch.quote(any())).thenReturn(ChargeCalculationResult.builder()
                .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                .resolvedCharges(List.of()).build());
        return merchant;
    }

    private CreatePayoutRequest suspenseRefund(String merchantTransactionId) {
        CreatePayoutRequest request = request();
        request.setMerchantTransactionId(merchantTransactionId);
        return request;
    }
    @Nested
    @DisplayName("A request from a known organisation is dispatched as an API payout; an unknown organisation, creation switched off or a reserved suspense reference is refused first")
    class Create {
        @Test
        void createsApiRequestForClaimedMerchant() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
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
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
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
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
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
        void rejectsReservedSuspenseReferencesEvenWhenCreationEnabled() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            CreatePayoutRequest request = request();
            request.setMerchantTransactionId("SUSPENSE_CASE:42");

            assertThatThrownBy(() -> service.create(12L, request))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
            verifyNoInteractions(dispatch);
        }

        @Test
        void createsASuspenseRefundFromThePlatformOrganisation() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "platformOrganisationId", 12L);
            platformReadyMerchant("suspense_case:7f1c");

            service.create(12L, suspenseRefund("suspense_case:7f1c"));

            ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
            verify(dispatch).accept(captured.capture());
            assertThat(captured.getValue().getOriginReference()).isEqualTo("suspense_case:7f1c");
        }

        @Test
        void rejectsASuspenseReferenceFromAnyOtherOrganisation() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "platformOrganisationId", 99L);
            platformReadyMerchant("suspense_case:7f1c");

            assertThatThrownBy(() -> service.create(12L, suspenseRefund("suspense_case:7f1c")))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
            verifyNoInteractions(dispatch);
        }
    }

    @Nested
    @DisplayName("quoteForMerchant runs the same checks and logic for a caller that already has the Merchant, e.g. the ops retry action")
    class MerchantEntryPoints {
        @Test
        void quoteForMerchantPricesWithoutAnOrganisationId() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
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
    @DisplayName("A quote returns the IDs and total debit Finance holds, and refuses reserved suspense references")
    class Quote {
        @Test
        void quoteReturnsTheIdsAndTotalsFinanceHolds() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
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
        void quoteRejectsReservedSuspenseReferences() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
            Merchant merchant = new Merchant();
            merchant.setId(5L);
            when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
            CreatePayoutRequest request = request();
            request.setMerchantTransactionId("SUSPENSE_CASE:42");

            assertThatThrownBy(() -> service.quote(12L, request))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
            verifyNoInteractions(dispatch);
        }

        @Test
        void quotesASuspenseRefundForThePlatformOrganisation() {
            org.springframework.test.util.ReflectionTestUtils.setField(service, "platformOrganisationId", 12L);
            platformReadyMerchant("suspense_case:7f1c");

            var result = service.quote(12L, suspenseRefund("suspense_case:7f1c"));

            assertThat(result.getMerchantId()).isEqualTo(5L);
            assertThat(result.getTotalDebit()).isEqualByComparingTo("100.00");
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
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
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
