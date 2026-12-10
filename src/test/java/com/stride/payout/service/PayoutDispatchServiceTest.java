package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutType;
import org.mockito.ArgumentCaptor;
import com.stride.payout.exception.PayoutRequestConflictException;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutMethodRegistry;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.provider.safke.b2c.DarajaB2cMethodHandler;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.imbank.payout.ImBankMethodHandler;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.util.PayoutRequestFingerprint;
import com.stride.shared.util.LogContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;

class PayoutDispatchServiceTest {
    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private final PayoutRequestedEvent event = request("origin-1", "100.00");

    private final PayoutEligibilityResolver eligibility = mock(PayoutEligibilityResolver.class);

    private final PayoutChargeResolver charges = mock(PayoutChargeResolver.class);

    private final ProviderTariffResolver tariffs = mock(ProviderTariffResolver.class);

    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);

    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);

    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);

    private final PayoutProvider provider = mock(PayoutProvider.class);

    private final PayoutDispatchWorker worker = mock(PayoutDispatchWorker.class);

    private PayoutDispatchService service() {
        when(provider.providerCode()).thenReturn("SAF_KE");
        PayoutProviderRegistry providers = new PayoutProviderRegistry(List.of(provider));
        return new PayoutDispatchService(new PayoutRequestValidator(), eligibility,
                new PayoutPricingResolver(charges, tariffs, providers),
                persistence, payouts, attempts, accounts, providers,
                new PayoutMethodRegistry(List.of(new DarajaB2cMethodHandler())), worker);
    }

    private void prepareNewRequest() {
        prepareNewRequest(BigDecimal.ZERO, BigDecimal.ZERO);
    }

    private void prepareNewRequest(BigDecimal customerCharges) {
        prepareNewRequest(customerCharges, BigDecimal.ZERO);
    }

    private void prepareNewRequest(BigDecimal customerCharges, BigDecimal merchantCharges) {
        when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                .thenReturn(Optional.empty());
        var route = new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE");
        when(eligibility.resolve(event)).thenReturn(route);
        when(charges.resolve(2L, new BigDecimal("100.00"))).thenReturn(ChargeCalculationResult.builder()
                .customerCharges(customerCharges).merchantCharges(merchantCharges).resolvedCharges(List.of()).build());
        when(persistence.create(any()))
                .thenReturn(new PreparedPayout(5L, 7L, "SAF_KE", "600000",
                        new BigDecimal("100.00").subtract(customerCharges)));
    }

    private void existingPayout() {
        existingPayout(BigDecimal.ZERO, BigDecimal.ZERO);
    }

    private void existingPayout(BigDecimal customerCharges, BigDecimal merchantCharges) {
        existingPayout(event.getPayoutId(), customerCharges, merchantCharges);
    }

    private void existingPayout(UUID publicId, BigDecimal customerCharges, BigDecimal merchantCharges) {
        Payout payout = new Payout();
        payout.setId(5L);
        payout.setPublicId(publicId);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setCustomerCharges(customerCharges);
        payout.setMerchantCharges(merchantCharges);
        payout.setRequestSha256(PayoutRequestFingerprint.computeFingerprint(event, "254712345678"));
        PayoutAttempt attempt = new PayoutAttempt();
        attempt.setId(7L);
        attempt.setSourceAccountId(3L);
        attempt.setProviderCode("SAF_KE");
        PayoutAccount account = new PayoutAccount();
        account.setIdentifier("600000");
        account.setAccountType("B2C_SHORTCODE");
        when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                .thenReturn(Optional.of(payout));
        when(attempts.findByPayoutIdAndAttemptNumber(5L, 1)).thenReturn(Optional.of(attempt));
        when(accounts.findById(3L)).thenReturn(Optional.of(account));
    }

    private PayoutRequestedEvent request(String originReference, String amount) {
        var requested = new PayoutRequestedEvent();
        requested.setMerchantId(1L);
        requested.setMerchantServiceId(2L);
        requested.setPayoutAccountId(3L);
        requested.setOriginReference(originReference);
        requested.setMethod("mobile_money");
        requested.setRecipientIdentifier("0712345678");
        requested.setAmount(new BigDecimal(amount));
        requested.setCurrency("KES");
        requested.setReference("invoice-1");
        requested.setPayoutId(UUID.randomUUID());
        requested.setQuotedCustomerCharges(BigDecimal.ZERO);
        requested.setQuotedMerchantCharges(BigDecimal.ZERO);
        return requested;
    }

    @Nested
    @DisplayName("A new request is saved and handed to the worker without calling the provider, using the routed provider's handler for its method")
    class NewRequest {
        @Test
        void acceptSavesANewPayoutAndHandsItToTheWorkerWithoutCallingDownstream() {
            prepareNewRequest();
            service().accept(event);
            verify(persistence).create(any());
            verify(persistence, never()).claim(any());
            verify(provider, never()).dispatch(any());
            verify(worker).dispatchNow(7L);
        }

        @Test
        void theRoutedProvidersHandlerIsChosenIgnoringTheMethodsCase() {
            prepareNewRequest();
            event.setMethod("MPESA");

            service().accept(event);

            verify(persistence).create(any());
            verify(worker).dispatchNow(7L);
        }
    }

    @Nested
    @DisplayName("A fractional amount, a method the provider does not support or a disabled provider is refused before anything is saved")
    class Refusals {
        @Test
        void creationRequiresFundingDetailsEvenWhenCalledOutsideTheController() {
            event.setQuotedMerchantCharges(null);
            assertThatThrownBy(() -> service().accept(event))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("payoutId and quoted charges");
            verifyNoInteractions(persistence, worker);
        }

        @Test
        void fractionalAmountIsRejectedBeforePersistence() {
            var invalid = request("origin-2", "100.01");
            when(eligibility.resolve(invalid)).thenReturn(new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE"));
            assertThatThrownBy(() -> service().accept(invalid))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("whole-unit");
            verifyNoInteractions(persistence);
            verifyNoInteractions(worker);
        }

        @Test
        void aMethodTheRoutedProviderDoesNotSupportIsRejectedBeforePersistence() {
            prepareNewRequest();
            event.setMethod("bank_transfer");

            assertThatThrownBy(() -> service().accept(event))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unsupported payout method");
            verifyNoInteractions(persistence);
            verifyNoInteractions(worker);
        }

        @Test
        void disabledProviderCreatesNothing() {
            prepareNewRequest();
            when(provider.sendingDisabled(any())).thenReturn(true);
            assertThatThrownBy(() -> service().accept(event)).isInstanceOf(ProviderDisabledException.class);
            verifyNoInteractions(persistence);
            verifyNoInteractions(worker);
        }

        @Test
        void refusesANewReversalWhenReversalSendingIsDisabledEvenIfB2cSendingIsNot() {
            prepareNewRequest();
            when(provider.sendingDisabled(PayoutType.PAYOUT)).thenReturn(false);
            when(provider.sendingDisabled(PayoutType.REVERSAL)).thenReturn(true);
            event.setType(PayoutType.REVERSAL);

            assertThatThrownBy(() -> service().accept(event)).isInstanceOf(ProviderDisabledException.class);
        }
    }

    @Nested
    @DisplayName("A replay reuses the saved payout without re-checking eligibility or the provider switch, and another payoutId is a conflict")
    class Replay {
        @Test
        void replayDoesNotRequireSourceToRemainEligibleForNewPayouts() {
            existingPayout();

            service().accept(event);

            verifyNoInteractions(eligibility);
            verify(worker).dispatchNow(7L);
        }

        @Test
        void concurrentReplayUsesTheAttemptSavedByTheWinningRequest() {
            prepareNewRequest();
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setPublicId(event.getPayoutId());
            payout.setAmount(new BigDecimal("100.00"));
            payout.setRequestSha256(PayoutRequestFingerprint.computeFingerprint(event, "254712345678"));
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setSourceAccountId(3L);
            attempt.setProviderCode("SAF_KE");
            PayoutAccount account = new PayoutAccount();
            account.setIdentifier("saved-shortcode");
            account.setAccountType("B2C_SHORTCODE");
            when(persistence.create(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                    .thenReturn(Optional.empty(), Optional.of(payout));
            when(attempts.findByPayoutIdAndAttemptNumber(5L, 1)).thenReturn(Optional.of(attempt));
            when(accounts.findById(3L)).thenReturn(Optional.of(account));

            service().accept(event);

            verify(worker).dispatchNow(7L);
        }

        @Test
        void concurrentReplayWithDifferentPayoutIdIsRejected() {
            prepareNewRequest();
            event.setPayoutId(UUID.randomUUID());
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setPublicId(UUID.randomUUID());
            payout.setAmount(new BigDecimal("100.00"));
            payout.setRequestSha256(PayoutRequestFingerprint.computeFingerprint(event, "254712345678"));
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setSourceAccountId(3L);
            attempt.setProviderCode("SAF_KE");
            PayoutAccount account = new PayoutAccount();
            account.setIdentifier("600000");
            account.setAccountType("B2C_SHORTCODE");
            when(persistence.create(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                    .thenReturn(Optional.empty(), Optional.of(payout));
            when(attempts.findByPayoutIdAndAttemptNumber(5L, 1)).thenReturn(Optional.of(attempt));
            when(accounts.findById(3L)).thenReturn(Optional.of(account));

            assertThatThrownBy(() -> service().accept(event))
                    .isInstanceOf(PayoutRequestConflictException.class)
                    .extracting("code").isEqualTo("PAYOUT_ID_CONFLICT");
            verifyNoInteractions(worker);
        }

        @Test
        void replayOfBankPayoutDoesNotRecheckCurrentBankOrSourceConfiguration() {
            UUID id = UUID.randomUUID();
            event.setPayoutId(id);
            event.setMethod("pesalink");
            event.setRecipientIdentifier("2044699985");
            event.setRecipientName("Jane");
            event.setBankCode("1");
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setPublicId(id);
            payout.setAmount(new BigDecimal("100.00"));
            payout.setCustomerCharges(BigDecimal.ZERO);
            payout.setMerchantCharges(BigDecimal.ZERO);
            payout.setRequestSha256(PayoutRequestFingerprint.computeFingerprint(event,
                    com.stride.payout.provider.spi.PayoutDestination.builder()
                            .recipientIdentifier("2044699985").destinationType("BANK_ACCOUNT")
                            .purpose("BUSINESS").bankCode("01").build()));
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setSourceAccountId(3L);
            attempt.setProviderCode("IM_KE");
            PayoutAccount account = new PayoutAccount();
            account.setIdentifier("no-longer-configured");
            account.setAccountType("BANK_ACCOUNT");
            when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                    .thenReturn(Optional.of(payout));
            when(attempts.findByPayoutIdAndAttemptNumber(5L, 1)).thenReturn(Optional.of(attempt));
            when(accounts.findById(3L)).thenReturn(Optional.of(account));
            BankRepository banks = mock(BankRepository.class);
            PayoutProviderRegistry providers = new PayoutProviderRegistry(List.of());
            PayoutDispatchService dispatch = new PayoutDispatchService(new PayoutRequestValidator(), eligibility,
                    new PayoutPricingResolver(charges, tariffs, providers),
                    persistence, payouts, attempts, accounts, providers,
                    new PayoutMethodRegistry(List.of(new ImBankMethodHandler(new ImBankConfig(), banks))), worker);

            dispatch.accept(event);

            verify(worker).dispatchNow(7L);
            verifyNoInteractions(banks, eligibility, charges);
        }

        @Test
        void acceptOnAReplayNeitherSendsNorReportsADisabledProvider() {
            existingPayout();
            when(provider.sendingDisabled()).thenReturn(true);
            service().accept(event);
            verify(persistence, never()).create(any());
            verify(persistence, never()).claim(any());
        }

        @Test
        void aReplayWithAChangedTypeIsRejectedAsAFingerprintMismatch() {
            existingPayout();
            event.setType(PayoutType.REFUND);

            assertThatThrownBy(() -> service().accept(event))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("reused with different payout details");
            verify(persistence, never()).create(any());
            verifyNoInteractions(worker);
        }

        @Test
        void aReplayWithAnotherPayoutIdIsAConflict() {
            existingPayout(UUID.randomUUID(), BigDecimal.ZERO, BigDecimal.ZERO);
            event.setPayoutId(UUID.randomUUID());

            assertThatThrownBy(() -> service().accept(event))
                    .isInstanceOf(PayoutRequestConflictException.class)
                    .extracting("code")
                    .isEqualTo("PAYOUT_ID_CONFLICT");
            verify(persistence, never()).create(any());
        }
    }

    @Nested
    @DisplayName("persistOrReplay sets payoutId in MDC for both a freshly created payout and a concurrently replayed one")
    class PayoutIdCorrelation {
        @Test
        void persistOrReplaySetsPayoutIdInMdcWhenANewPayoutIsCreated() {
            prepareNewRequest();

            service().accept(event);

            assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("5");
        }

        @Test
        void persistOrReplaySetsPayoutIdInMdcWhenAnExistingPayoutIsReplayed() {
            prepareNewRequest();
            Payout payout = new Payout();
            payout.setId(5L);
            payout.setPublicId(event.getPayoutId());
            payout.setAmount(new BigDecimal("100.00"));
            payout.setRequestSha256(PayoutRequestFingerprint.computeFingerprint(event, "254712345678"));
            PayoutAttempt attempt = new PayoutAttempt();
            attempt.setId(7L);
            attempt.setSourceAccountId(3L);
            attempt.setProviderCode("SAF_KE");
            PayoutAccount account = new PayoutAccount();
            account.setIdentifier("saved-shortcode");
            account.setAccountType("B2C_SHORTCODE");
            when(persistence.create(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
            when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                    .thenReturn(Optional.empty(), Optional.of(payout));
            when(attempts.findByPayoutIdAndAttemptNumber(5L, 1)).thenReturn(Optional.of(attempt));
            when(accounts.findById(3L)).thenReturn(Optional.of(account));

            service().accept(event);

            assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("5");
        }
    }

    @Nested
    @DisplayName("A quote prices a new request without saving, returns a replay's stored charges, and refuses a disabled provider like create")
    class Quote {
        @Test
        void quoteOfANewRequestPricesItWithoutSaving() {
            prepareNewRequest(new BigDecimal("5.00"), new BigDecimal("2.00"));

            var result = service().quote(event);

            assertThat(result.getCustomerCharges()).isEqualTo(new BigDecimal("5.00"));
            assertThat(result.getMerchantCharges()).isEqualTo(new BigDecimal("2.00"));
            verifyNoInteractions(persistence);
        }

        @Test
        void quoteOfAReplayReturnsTheStoredChargesWithoutCheckingEligibility() {
            existingPayout(new BigDecimal("5.00"), new BigDecimal("2.00"));

            var result = service().quote(event);

            assertThat(result.getCustomerCharges()).isEqualTo(new BigDecimal("5.00"));
            assertThat(result.getMerchantCharges()).isEqualTo(new BigDecimal("2.00"));
            verifyNoInteractions(eligibility, charges);
        }

        @Test
        void quoteRefusesADisabledProviderLikeCreate() {
            prepareNewRequest();
            when(provider.sendingDisabled(any())).thenReturn(true);
            assertThatThrownBy(() -> service().quote(event)).isInstanceOf(ProviderDisabledException.class);
        }

        @Test
        void pricesANewRequestAtZeroChargesWithoutConsultingTheFeeResolverWhenChargesAreNotApplied() {
            prepareNewRequest();
            event.setType(PayoutType.REVERSAL);
            event.setApplySystemCharges(false);
            event.setAccountReference("SKE52PAWR9");

            ChargeCalculationResult result = service().quote(event);

            assertThat(result.getCustomerCharges()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(result.getMerchantCharges()).isEqualByComparingTo(BigDecimal.ZERO);
            verify(charges, never()).resolve(any(), any());
        }
    }

    @Nested
    @DisplayName("Create saves only when the quoted charges still match the current price")
    class QuotedCharges {
        @Test
        void createRefusesChargesThatNoLongerMatchTheQuote() {
            prepareNewRequest(BigDecimal.ZERO, new BigDecimal("3.00"));
            event.setQuotedMerchantCharges(new BigDecimal("2.00"));

            assertThatThrownBy(() -> service().accept(event))
                    .isInstanceOf(PayoutRequestConflictException.class)
                    .extracting("code")
                    .isEqualTo("CHARGES_CHANGED");
            verify(persistence, never()).create(any());
        }

        @Test
        void createWithMatchingQuotedChargesSaves() {
            event.setQuotedCustomerCharges(new BigDecimal("5.00"));
            event.setQuotedMerchantCharges(new BigDecimal("2.00"));
            prepareNewRequest(new BigDecimal("5.00"), new BigDecimal("2.00"));

            service().accept(event);

            verify(persistence).create(any());
            verify(worker).dispatchNow(7L);
        }

        @Test
        void createPersistsAReversalWithNoRecipientAgainstTheOriginalTransaction() {
            prepareNewRequest();
            event.setType(PayoutType.REVERSAL);
            event.setApplySystemCharges(false);
            event.setRecipientIdentifier(null);
            event.setAccountReference("SKE52PAWR9");

            service().accept(event);

            ArgumentCaptor<PayoutCreationCommand> created = ArgumentCaptor.forClass(PayoutCreationCommand.class);
            verify(persistence).create(created.capture());
            assertThat(created.getValue().getDestination().getDestinationType()).isEqualTo("TRANSACTION");
            assertThat(created.getValue().getDestination().getRecipientIdentifier()).isEqualTo("SKE52PAWR9");
        }

        @Test
        void createPersistsAReversalWhoseResolvedChargesMatchItsOwnZeroQuote() {
            prepareNewRequest();
            event.setType(PayoutType.REVERSAL);
            event.setApplySystemCharges(false);
            event.setAccountReference("SKE52PAWR9");
            event.setQuotedCustomerCharges(BigDecimal.ZERO);
            event.setQuotedMerchantCharges(BigDecimal.ZERO);
            event.setPayoutId(UUID.randomUUID());

            assertThatCode(() -> service().accept(event)).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("A new request is priced only when applySystemCharges is true, whatever its type")
    class Pricing {
        @Test
        void systemChargesOffPricesNoChargeTypes() {
            prepareNewRequest();
            event.setType(PayoutType.REVERSAL);
            event.setAccountReference("SKE52PAWR9");
            event.setApplySystemCharges(false);

            ChargeCalculationResult result = service().quote(event);

            assertThat(result.getCustomerCharges()).isEqualByComparingTo("0");
            assertThat(result.getMerchantCharges()).isEqualByComparingTo("0");
            verifyNoInteractions(charges);
        }

        @Test
        void chargesAppliedResolvesTheFeePlanWhateverTheType() {
            prepareNewRequest();
            event.setType(PayoutType.REVERSAL);
            event.setAccountReference("SKE52PAWR9");
            event.setApplySystemCharges(true);

            service().quote(event);

            verify(charges).resolve(event.getMerchantServiceId(), event.getAmount());
        }

        @Test
        void chargesNotAppliedOnAPayoutTypeAlsoPricesNothing() {
            prepareNewRequest();
            event.setApplySystemCharges(false);

            service().quote(event);

            verifyNoInteractions(charges);
        }
    }

    @Nested
    @DisplayName("The provider's tariff line is added when applyProviderCharges is true, independently of system charges")
    class ProviderCharges {
        private ResolvedCharge providerLine() {
            return ResolvedCharge.builder().chargeTypeId(30L).feePlanId(40L).baseAmount(new BigDecimal("100.00"))
                    .amount(new BigDecimal("15.00")).paidBy(PaidBy.MERCHANT).ledgerAccountCode("PROVIDER_FEE").build();
        }

        private ResolvedCharge systemLine() {
            return ResolvedCharge.builder().chargeTypeId(1L).feePlanId(2L).baseAmount(new BigDecimal("100.00"))
                    .amount(new BigDecimal("10.00")).paidBy(PaidBy.MERCHANT).ledgerAccountCode("PLATFORM_FEE").build();
        }

        @Test
        void providerChargesOnAddTheLineAndRaiseTheTotalDebit() {
            prepareNewRequest(BigDecimal.ZERO, new BigDecimal("10.00"));
            when(charges.resolve(2L, new BigDecimal("100.00"))).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(new BigDecimal("10.00"))
                    .resolvedCharges(List.of(systemLine())).build());
            when(tariffs.resolve("SAF_KE", PayoutType.PAYOUT, new BigDecimal("100.00")))
                    .thenReturn(Optional.of(providerLine()));
            event.setApplyProviderCharges(true);

            ChargeCalculationResult result = service().quote(event);

            assertThat(result.getMerchantCharges()).isEqualByComparingTo("25.00");
            assertThat(event.getAmount().add(result.getMerchantCharges())).isEqualByComparingTo("125.00");
            assertThat(result.getResolvedCharges()).extracting(ResolvedCharge::getChargeTypeId)
                    .containsExactly(1L, 30L);
        }

        @Test
        void providerChargesOffNeverConsultsTheTariff() {
            prepareNewRequest();
            event.setApplyProviderCharges(false);

            service().quote(event);

            verifyNoInteractions(tariffs);
        }

        @Test
        void systemChargesOffProviderOnPricesOnlyTheTariff() {
            prepareNewRequest();
            event.setType(PayoutType.REFUND);
            event.setApplySystemCharges(false);
            event.setApplyProviderCharges(true);
            when(tariffs.resolve("SAF_KE", PayoutType.REFUND, new BigDecimal("100.00")))
                    .thenReturn(Optional.of(providerLine()));

            ChargeCalculationResult result = service().quote(event);

            assertThat(result.getMerchantCharges()).isEqualByComparingTo("15.00");
            assertThat(result.getCustomerCharges()).isEqualByComparingTo("0");
            assertThat(result.getResolvedCharges()).containsExactly(providerLine());
            verifyNoInteractions(charges);
        }

        @Test
        void aPlatformPaymentWithSystemChargesOffPricesOnlyItsOwnTariff() {
            prepareNewRequest();
            event.setType(PayoutType.PLATFORM_PAYMENT);
            event.setApplySystemCharges(false);
            event.setApplyProviderCharges(true);
            when(tariffs.resolve("SAF_KE", PayoutType.PLATFORM_PAYMENT, new BigDecimal("100.00")))
                    .thenReturn(Optional.of(providerLine()));

            ChargeCalculationResult result = service().quote(event);

            assertThat(result.getMerchantCharges()).isEqualByComparingTo("15.00");
            assertThat(result.getCustomerCharges()).isEqualByComparingTo("0");
            verifyNoInteractions(charges);
        }

        @Test
        void aMissingTypeIsLookedUpAsAPayout() {
            prepareNewRequest();
            event.setType(null);

            service().quote(event);

            verify(tariffs).resolve("SAF_KE", PayoutType.PAYOUT, new BigDecimal("100.00"));
        }
    }
}
