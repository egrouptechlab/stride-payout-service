package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PaymentProviderRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A payout account outside the merchant's assignments must be indistinguishable from a missing one. */
class PayoutEligibilityResolverTest {
    private final MerchantRepository merchants = mock(MerchantRepository.class);

    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);

    private final MerchantPayoutAccountRepository assignments = mock(MerchantPayoutAccountRepository.class);

    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);

    private final PayoutEligibilityResolver resolver = new PayoutEligibilityResolver(merchants, services,
            assignments, accounts, mock(PaymentProviderRepository.class), mock(CurrencyRepository.class));

    @BeforeEach
    void merchantAndService() {
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        when(merchants.findById(5L)).thenReturn(Optional.of(merchant));
        when(services.findById(7L)).thenReturn(Optional.of(new MerchantService()));
    }

    private PayoutRequestedEvent eventFor(Long payoutAccountId) {
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setMerchantId(5L);
        event.setMerchantServiceId(7L);
        event.setPayoutAccountId(payoutAccountId);
        return event;
    }

    @Nested
    @DisplayName("Another merchant's payout account is refused with exactly the same message as a missing one")
    class UnknownAccounts {
        @Test
        void anotherMerchantsAccountIsReportedExactlyLikeAMissingOne() {
            PayoutAccount othersAccount = new PayoutAccount();
            othersAccount.setId(2L);
            when(accounts.findById(2L)).thenReturn(Optional.of(othersAccount));
            when(assignments.findByMerchantIdAndPayoutAccountId(5L, 2L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> resolver.resolve(eventFor(2L)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("unknown payout account");
            verifyNoInteractions(accounts);
        }

        @Test
        void aMissingAccountGivesTheSameMessage() {
            when(assignments.findByMerchantIdAndPayoutAccountId(5L, 99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> resolver.resolve(eventFor(99L)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("unknown payout account");
        }
    }
}
