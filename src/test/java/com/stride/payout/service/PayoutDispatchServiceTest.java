package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutMethodRegistry;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.provider.safke.b2c.DarajaB2cMethodHandler;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.service.callback.PayoutCallbackPersistenceService;
import com.stride.payout.util.PayoutRequestFingerprint;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import com.stride.payout.finance.FinanceReservationClient;

class PayoutDispatchServiceTest {
    private final PayoutRequestedEvent event = request("origin-1", "100.00");
    private final PayoutEligibilityResolver eligibility = mock(PayoutEligibilityResolver.class);
    private final PayoutChargeResolver charges = mock(PayoutChargeResolver.class);
    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);
    private final PayoutCallbackPersistenceService callbacks = mock(PayoutCallbackPersistenceService.class);
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);
    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);
    private final PayoutProvider provider = mock(PayoutProvider.class);
    private final FinanceReservationClient reservation = mock(FinanceReservationClient.class);
    private final PayoutDispatchWorker worker = mock(PayoutDispatchWorker.class);

    private PayoutDispatchService service() {
        when(provider.code()).thenReturn("SAF_KE");
        return new PayoutDispatchService(new PayoutRequestValidator(), eligibility,
                charges, persistence, callbacks, payouts, attempts, accounts,
                new PayoutProviderRegistry(List.of(provider)),
                new PayoutMethodRegistry(List.of(new DarajaB2cMethodHandler())),
                new PayoutSender(persistence, callbacks, reservation), worker);
    }

    private void prepareNewRequest() {
        prepareNewRequest(BigDecimal.ZERO);
    }

    private void prepareNewRequest(BigDecimal customerCharges) {
        when(payouts.findByMerchantIdAndMerchantTransactionReference(1L, "origin-1"))
                .thenReturn(Optional.empty());
        var route = new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE");
        when(eligibility.resolve(event)).thenReturn(route);
        when(charges.resolve(2L, new BigDecimal("100.00"))).thenReturn(ChargeCalculationResult.builder()
                .customerCharges(customerCharges).merchantCharges(BigDecimal.ZERO).resolvedCharges(List.of()).build());
        when(persistence.create(any()))
                .thenReturn(new PreparedPayout(5L, 7L, "SAF_KE", "600000",
                        new BigDecimal("100.00").subtract(customerCharges)));
    }

    @Test
    void duplicateClaimNeverCallsProvider() {
        prepareNewRequest();
        service().handle(event);
        verify(provider, never()).dispatch(any());
    }

    @Test
    void replayDoesNotRequireSourceToRemainEligibleForNewPayouts() {
        Payout payout = new Payout();
        payout.setId(5L);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setRequestSha256(PayoutRequestFingerprint.fingerprint(event, "+254712345678"));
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

        service().handle(event);

        verifyNoInteractions(eligibility);
        verify(provider, never()).dispatch(any());
    }

    @Test
    void concurrentReplayUsesTheRouteSavedByTheWinningRequest() {
        prepareNewRequest();
        Payout payout = new Payout();
        payout.setId(5L);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setRequestSha256(PayoutRequestFingerprint.fingerprint(event, "+254712345678"));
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
        when(persistence.claim(7L)).thenReturn(true);
        when(provider.dispatch(any(PayoutProviderRequest.class))).thenReturn(new AcceptedPayout("C1"));

        service().handle(event);

        ArgumentCaptor<PayoutProviderRequest> request = ArgumentCaptor.forClass(PayoutProviderRequest.class);
        verify(provider).dispatch(request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().getSourceIdentifier())
                .isEqualTo("saved-shortcode");
    }

    @Test
    void acceptedResponseIsRecordedAfterClaim() {
        prepareNewRequest(new BigDecimal("5.00"));
        when(persistence.claim(7L)).thenReturn(true);
        when(provider.dispatch(any(PayoutProviderRequest.class))).thenReturn(new AcceptedPayout("C1"));
        service().handle(event);
        ArgumentCaptor<PayoutProviderRequest> request = ArgumentCaptor.forClass(PayoutProviderRequest.class);
        verify(provider).dispatch(request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().getAmount()).isEqualByComparingTo("95.00");
        verify(persistence).record(5L, 7L, new AcceptedPayout("C1"));
        verify(callbacks).applyUnmatched(3L, "C1");
    }

    @Test
    void financeFailureReleasesClaimBeforeProviderContact() {
        prepareNewRequest();
        when(persistence.claim(7L)).thenReturn(true);
        doThrow(new IllegalStateException("finance unavailable")).when(reservation).reserve(5L);
        assertThatThrownBy(() -> service().handle(event)).isInstanceOf(IllegalStateException.class);
        verify(persistence).releaseUnsent(7L);
        verify(provider, never()).dispatch(any());
    }

    @Test
    void authenticationFailureBeforeSubmissionReleasesClaim() {
        prepareNewRequest();
        when(persistence.claim(7L)).thenReturn(true);
        when(provider.dispatch(any(PayoutProviderRequest.class)))
                .thenThrow(new PreDispatchException(new RuntimeException()));
        assertThatThrownBy(() -> service().handle(event)).isInstanceOf(PreDispatchException.class);
        verify(persistence).releaseUnsent(7L);
    }

    @Test
    void fractionalAmountIsRejectedBeforePersistence() {
        var invalid = request("origin-2", "100.01");
        when(eligibility.resolve(invalid)).thenReturn(new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE"));
        assertThatThrownBy(() -> service().handle(invalid))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("whole-unit");
        verifyNoInteractions(persistence);
    }

    @Test
    void ownReferenceIsSavedBeforeDispatchAndCallbacksApplyAfterAnUncertainOutcome() {
        prepareNewRequest();
        when(persistence.claim(7L)).thenReturn(true);
        when(provider.reference(5L, "600000")).thenReturn(Optional.of("900000000005"));
        when(provider.dispatch(any(PayoutProviderRequest.class))).thenReturn(new UncertainPayout("timeout"));
        service().handle(event);
        var order = inOrder(persistence, provider, callbacks);
        order.verify(persistence).assignReference(5L, 7L, "900000000005");
        order.verify(provider).dispatch(any(PayoutProviderRequest.class));
        order.verify(callbacks).applyUnmatched(3L, "900000000005");
    }

    @Test
    void disabledProviderNeitherReservesNorSendsAnUnsentAttempt() {
        existingPayout();
        when(persistence.claim(7L)).thenReturn(true);
        when(provider.sendingDisabled()).thenReturn(true);
        assertThatThrownBy(() -> service().handle(event)).isInstanceOf(ProviderDisabledException.class);
        verify(persistence).releaseUnsent(7L);
        verify(persistence, never()).assignReference(any(), any(), any());
        verify(provider, never()).dispatch(any());
        verifyNoInteractions(reservation);
    }

    @Test
    void disabledProviderStillAcceptsAReplayOfAnAlreadyClaimedPayout() {
        existingPayout();
        when(persistence.claim(7L)).thenReturn(false);
        when(provider.sendingDisabled()).thenReturn(true);
        service().handle(event);
        verify(persistence, never()).releaseUnsent(7L);
        verifyNoInteractions(reservation);
    }

    private void existingPayout() {
        Payout payout = new Payout();
        payout.setId(5L);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setRequestSha256(PayoutRequestFingerprint.fingerprint(event, "+254712345678"));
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

    @Test
    void disabledProviderCreatesNothing() {
        prepareNewRequest();
        when(provider.sendingDisabled()).thenReturn(true);
        assertThatThrownBy(() -> service().handle(event)).isInstanceOf(ProviderDisabledException.class);
        verifyNoInteractions(persistence);
    }

    @Test
    void acceptSavesANewPayoutAndHandsItToTheWorkerWithoutCallingDownstream() {
        prepareNewRequest();
        service().accept(event);
        verify(persistence).create(any());
        verify(persistence, never()).claim(any());
        verify(provider, never()).dispatch(any());
        verifyNoInteractions(reservation, callbacks);
        verify(worker).dispatchNow(any());
    }

    @Test
    void acceptOnAReplayNeitherSendsNorReportsADisabledProvider() {
        existingPayout();
        when(provider.sendingDisabled()).thenReturn(true);
        service().accept(event);
        verify(persistence, never()).create(any());
        verify(persistence, never()).claim(any());
        verifyNoInteractions(reservation);
    }

    @Test
    void aFailureAfterTheProviderCallNeverReleasesTheAttempt() {
        prepareNewRequest();
        when(persistence.claim(7L)).thenReturn(true);
        when(provider.dispatch(any(PayoutProviderRequest.class))).thenReturn(new AcceptedPayout("C1"));
        doThrow(new IllegalStateException("db down")).when(persistence).record(any(), any(), any());
        assertThatThrownBy(() -> service().handle(event)).isInstanceOf(IllegalStateException.class);
        verify(persistence, never()).releaseUnsent(any());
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
        return requested;
    }
}
