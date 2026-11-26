package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.PayoutFilterDto;
import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.shared.dto.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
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

    @Test
    void listsOnlyOwnedPayoutsWithPagination() {
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantTransactionReference("merchant-1");
        payout.setStatus(PayoutStatus.SUCCESS);
        when(payouts.findWithFilters(eq(5L), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(payout), PageRequest.of(0, 20), 1));

        PageResponse<PayoutSummaryResponse> result = service.list(12L, new PayoutFilterDto());

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getTotalElements()).isEqualTo(1);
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

        service.list(12L, filters);

        ArgumentCaptor<LocalDateTime> submittedTo = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(payouts).findWithFilters(any(), any(), any(), submittedTo.capture(), any(), any(), any());
        assertThat(submittedTo.getValue()).isEqualTo(LocalDateTime.of(2026, 11, 21, 0, 0));
    }
}
