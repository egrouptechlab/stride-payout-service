package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.exception.PayoutRequestConflictException;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.safke.b2c.DarajaB2cMethodHandler;
import com.stride.payout.provider.spi.PayoutMethodRegistry;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.util.PayoutRequestFingerprint;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Finance re-forwards a request whose first answer it lost. When Payout already saved that payout,
 * the replay must be answered from the saved payout even if the creation switch, the service code
 * or the payout-account assignment has changed since: a refusal would read to Finance as "nothing
 * was saved" and release the hold of a payout that is in flight. Runs the real
 * {@link PayoutRequestService} over the real {@link PayoutDispatchService} replay path.
 */
class PayoutRequestReplayTest {
    private static final long MERCHANT_ID = 5L;

    private static final long SERVICE_ID = 7L;

    private static final long ACCOUNT_ID = 3L;

    private static final UUID PAYOUT_ID = UUID.fromString("01900000-0000-7000-8000-0000000000c1");

    private final MerchantRepository merchants = mock(MerchantRepository.class);

    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);

    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final MerchantPayoutAccountRepository assignments = mock(MerchantPayoutAccountRepository.class);

    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);

    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);

    private final PayoutEligibilityResolver eligibility = mock(PayoutEligibilityResolver.class);

    private final PayoutChargeResolver charges = mock(PayoutChargeResolver.class);

    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);

    private final PayoutDispatchWorker worker = mock(PayoutDispatchWorker.class);

    private final PayoutProvider provider = mock(PayoutProvider.class);

    private PayoutRequestService service;

    @BeforeEach
    void setUp() {
        when(provider.code()).thenReturn("SAF_KE");
        PayoutDispatchService dispatch = new PayoutDispatchService(new PayoutRequestValidator(), eligibility,
                charges, persistence, payouts, attempts, accounts,
                new PayoutProviderRegistry(List.of(provider)),
                new PayoutMethodRegistry(List.of(new DarajaB2cMethodHandler())), worker);
        service = new PayoutRequestService(merchants, services, payouts, dispatch, assignments, accounts);
        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT_ID);
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
    }

    private void creationEnabled(boolean enabled) {
        ReflectionTestUtils.setField(service, "merchantCreationEnabled", enabled);
    }

    /** The payout Finance's first forward saved: service 7, account 3, attempt 70 on SAF_KE. */
    private void storedPayout() {
        Payout payout = new Payout();
        payout.setId(50L);
        payout.setPublicId(PAYOUT_ID);
        payout.setMerchantId(MERCHANT_ID);
        payout.setMerchantServiceId(SERVICE_ID);
        payout.setPayoutAccountId(ACCOUNT_ID);
        payout.setMerchantTransactionReference("merchant-1");
        payout.setStatus(PayoutStatus.SUBMITTED);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setCustomerCharges(new BigDecimal("5.00"));
        payout.setMerchantCharges(new BigDecimal("2.00"));
        payout.setRequestSha256(PayoutRequestFingerprint.fingerprint(originalEvent(), "+254712345678"));
        PayoutAttempt attempt = new PayoutAttempt();
        attempt.setId(70L);
        attempt.setSourceAccountId(ACCOUNT_ID);
        attempt.setProviderCode("SAF_KE");
        PayoutAccount account = new PayoutAccount();
        account.setId(ACCOUNT_ID);
        account.setIdentifier("700333");
        account.setAccountType("B2C_SHORTCODE");
        MerchantService merchantService = new MerchantService();
        merchantService.setId(SERVICE_ID);
        merchantService.setServiceCode("payouts");
        when(payouts.findByMerchantIdAndMerchantTransactionReference(MERCHANT_ID, "merchant-1"))
                .thenReturn(Optional.of(payout));
        when(attempts.findByPayoutIdAndAttemptNumber(50L, 1)).thenReturn(Optional.of(attempt));
        when(accounts.findById(ACCOUNT_ID)).thenReturn(Optional.of(account));
        when(services.findById(SERVICE_ID)).thenReturn(Optional.of(merchantService));
    }

    /** The event the first forward was created from, before any configuration changed. */
    private PayoutRequestedEvent originalEvent() {
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setMerchantId(MERCHANT_ID);
        event.setMerchantServiceId(SERVICE_ID);
        event.setPayoutAccountId(ACCOUNT_ID);
        event.setOriginReference("merchant-1");
        event.setMethod("mpesa");
        event.setAmount(new BigDecimal("100.00"));
        event.setCurrency("KES");
        event.setReference("invoice-1");
        return event;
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
    @DisplayName("An identical replay of a saved payout is answered from it even after merchant creation is switched off, the service code stops resolving or the account is unassigned")
    class IdenticalReplay {
        @Test
        void anIdenticalReplaySucceedsWithMerchantCreationSwitchedOff() {
            storedPayout();
            creationEnabled(false);

            var result = service.create(12L, request());

            assertThat(result.getPayoutId()).isEqualTo(PAYOUT_ID);
            assertThat(result.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
            verify(worker).dispatchNow(70L);
            verify(persistence, never()).create(any());
        }

        @Test
        void anIdenticalReplaySucceedsAfterTheServiceCodeStopsResolvingAndTheAccountIsUnassigned() {
            storedPayout();
            creationEnabled(true);
            when(services.findByMerchantIdAndServiceCode(MERCHANT_ID, "payouts")).thenReturn(Optional.empty());
            when(assignments.findByMerchantId(MERCHANT_ID)).thenReturn(List.of());

            var result = service.create(12L, request());

            assertThat(result.getPayoutId()).isEqualTo(PAYOUT_ID);
            verify(worker).dispatchNow(70L);
            verify(persistence, never()).create(any());
            verifyNoInteractions(eligibility, charges);
        }
    }

    @Nested
    @DisplayName("A replay with another payoutId is a conflict and one with changed details is refused")
    class ChangedReplay {
        @Test
        void aReplayWithAnotherPayoutIdIsStillAConflict() {
            storedPayout();
            creationEnabled(false);
            CreatePayoutRequest request = request();
            request.setPayoutId(UUID.randomUUID());

            assertThatThrownBy(() -> service.create(12L, request))
                    .isInstanceOf(PayoutRequestConflictException.class)
                    .extracting("code")
                    .isEqualTo("PAYOUT_ID_CONFLICT");
            verifyNoInteractions(worker, persistence);
        }

        @Test
        void aReplayWithChangedDetailsIsStillRefused() {
            storedPayout();
            creationEnabled(true);
            CreatePayoutRequest request = request();
            request.setAmount(new BigDecimal("200.00"));

            assertThatThrownBy(() -> service.create(12L, request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("different payout details");
            verifyNoInteractions(worker, persistence);
        }
    }

    @Nested
    @DisplayName("A request naming another service code, or a genuinely new request, still gets the new-request checks and is 503 while creation is off")
    class NewRequestChecks {
        @Test
        void aReplayNamingAnotherServiceCodeTakesTheNewRequestChecks() {
            storedPayout();
            creationEnabled(false);
            CreatePayoutRequest request = request();
            request.setServiceCode("other");

            assertThatThrownBy(() -> service.create(12L, request))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("503");
            verifyNoInteractions(worker, persistence);
        }

        @Test
        void aNewRequestWithMerchantCreationSwitchedOffIsStill503() {
            when(payouts.findByMerchantIdAndMerchantTransactionReference(MERCHANT_ID, "merchant-1"))
                    .thenReturn(Optional.empty());
            creationEnabled(false);

            assertThatThrownBy(() -> service.create(12L, request()))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("503");
            verifyNoInteractions(worker, persistence, services, assignments);
        }
    }
}
