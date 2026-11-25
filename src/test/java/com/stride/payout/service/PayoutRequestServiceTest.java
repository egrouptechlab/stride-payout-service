package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutRepository;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

class PayoutRequestServiceTest {
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutDispatchService dispatch = mock(PayoutDispatchService.class);
    private final PayoutRequestService service = new PayoutRequestService(merchants, services, payouts, dispatch);

    @Test
    void rejectsMerchantCreationByDefaultBeforeDispatch() {
        assertThatThrownBy(() -> service.create(12L, request()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("503");
        verifyNoInteractions(merchants, services, payouts, dispatch);
    }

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
                .thenReturn(Optional.of(payout));

        var result = service.create(12L, request());

        ArgumentCaptor<PayoutRequestedEvent> captured = ArgumentCaptor.forClass(PayoutRequestedEvent.class);
        verify(dispatch).handle(captured.capture());
        assertThat(captured.getValue().getMerchantId()).isEqualTo(5L);
        assertThat(captured.getValue().getMerchantServiceId()).isEqualTo(7L);
        assertThat(captured.getValue().getChannel()).isEqualTo("API");
        assertThat(captured.getValue().getMethod()).isEqualTo("mpesa");
        assertThat(captured.getValue().getRecipientIdentifier()).isEqualTo("0712345678");
        assertThat(result.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
    }

    @Test
    void rejectsUnknownOrganisationBeforeDispatch() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
        assertThatThrownBy(() -> service.create(12L, request())).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(dispatch);
    }

    @Test
    void rejectsReservedSuspenseReferencesEvenWhenCreationEnabled() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "merchantCreationEnabled", true);
        CreatePayoutRequest request = request();
        request.setMerchantTransactionId("SUSPENSE_CASE:42");

        assertThatThrownBy(() -> service.create(12L, request))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        verifyNoInteractions(dispatch);
    }

    @Test
    void readsOnlyPayoutsOwnedByClaimedMerchant() {
        Merchant merchant = new Merchant();
        merchant.setId(5L);
        UUID payoutId = UUID.randomUUID();
        when(merchants.findByOrganisationId(12L)).thenReturn(Optional.of(merchant));
        when(payouts.findByPublicIdAndMerchantId(payoutId, 5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(12L, payoutId))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        verify(payouts).findByPublicIdAndMerchantId(payoutId, 5L);
    }

    private CreatePayoutRequest request() {
        CreatePayoutRequest request = new CreatePayoutRequest();
        request.setMerchantTransactionId("merchant-1");
        request.setServiceCode("payouts");
        request.setPayoutAccountId(3L);
        request.setRecipientIdentifier("0712345678");
        request.setAmount(new BigDecimal("100.00"));
        request.setCurrency("KES");
        request.setReference("invoice-1");
        return request;
    }
}
