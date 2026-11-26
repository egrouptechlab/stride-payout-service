package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutRepository;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class PayoutLookupServiceTest {
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutLookupService service = new PayoutLookupService(merchants, payouts);

    @Test
    void readsOnlyPayoutsOwnedByClaimedMerchant() {
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        UUID payoutId = UUID.randomUUID();
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
        when(payouts.findByPublicIdAndMerchantId(payoutId, 5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(12L, payoutId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
    }

    @Test
    void returnsFullSummaryForOwnedPayout() {
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantTransactionReference("merchant-1");
        payout.setStatus(PayoutStatus.SUCCESS);
        payout.setDestinationType("MOBILE_WALLET");
        payout.setDestinationAccount("0712345678");
        payout.setPayoutAccountId(3L);
        payout.setMerchantServiceId(7L);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setCurrency("KES");
        payout.setCustomerCharges(BigDecimal.ZERO);
        payout.setMerchantCharges(new BigDecimal("5.00"));
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
        when(payouts.findByPublicIdAndMerchantId(payout.getPublicId(), 5L)).thenReturn(Optional.of(payout));

        PayoutSummaryResponse result = service.get(12L, payout.getPublicId());

        assertThat(result.getMerchantTransactionId()).isEqualTo("merchant-1");
        assertThat(result.getDestinationAccount()).isEqualTo("0712345678");
        assertThat(result.getMerchantCharges()).isEqualTo(new BigDecimal("5.00"));
    }
}
