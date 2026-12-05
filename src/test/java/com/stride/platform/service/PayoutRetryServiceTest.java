package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.Bank;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.service.PayoutRequestService;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

class PayoutRetryServiceTest {
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);
    private final PayoutAccountRepository accounts = mock(PayoutAccountRepository.class);
    private final BankRepository banks = mock(BankRepository.class);
    private final PayoutRequestService requests = mock(PayoutRequestService.class);

    private final PayoutRetryService service =
            new PayoutRetryService(payouts, merchants, services, accounts, banks, requests);

    private Payout failedNotSentPayout() {
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantId(5L);
        payout.setMerchantServiceId(7L);
        payout.setPayoutAccountId(3L);
        payout.setMerchantTransactionReference("merchant-1");
        payout.setMethod("mpesa_till");
        payout.setDestinationAccount("0712345678");
        payout.setRecipientName("Jane Doe");
        payout.setAmount(new BigDecimal("100.00"));
        payout.setCurrency("KES");
        payout.setDescription("invoice-1");
        payout.setDestinationReference("ref-1");
        payout.setPayoutType(PayoutType.PAYOUT);
        payout.setStatus(PayoutStatus.FAILED);
        payout.setResultCode("NOT_SENT");
        return payout;
    }

    @Test
    void refusesAnUnknownPublicId() {
        UUID id = UUID.randomUUID();
        when(payouts.findByPublicId(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.retry(id))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
    }

    @Test
    void refusesAPayoutThatIsNotFailed() {
        Payout payout = failedNotSentPayout();
        payout.setStatus(PayoutStatus.UNKNOWN);
        when(payouts.findByPublicId(payout.getPublicId())).thenReturn(Optional.of(payout));

        assertThatThrownBy(() -> service.retry(payout.getPublicId()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verifyNoInteractions(merchants, requests);
    }

    @Test
    void refusesAFailedPayoutWithADifferentResultCode() {
        Payout payout = failedNotSentPayout();
        payout.setResultCode("AMOUNT_MISMATCH");
        when(payouts.findByPublicId(payout.getPublicId())).thenReturn(Optional.of(payout));

        assertThatThrownBy(() -> service.retry(payout.getPublicId()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verifyNoInteractions(merchants, requests);
    }

    @Test
    void refusesAPayoutWithNoStoredMethod() {
        Payout payout = failedNotSentPayout();
        payout.setMethod(null);
        when(payouts.findByPublicId(payout.getPublicId())).thenReturn(Optional.of(payout));

        assertThatThrownBy(() -> service.retry(payout.getPublicId()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verifyNoInteractions(merchants, requests);
    }

    @Test
    void buildsANewReferenceThatNeverExceeds64CharactersAndStartsWithRetry() {
        Payout payout = failedNotSentPayout();
        payout.setMerchantTransactionReference(
                "a-very-long-original-merchant-transaction-reference-that-is-sixty-four-characters-long");
        arrangeSuccessfulLookupsFor(payout);

        service.retry(payout.getPublicId());

        ArgumentCaptor<CreatePayoutRequest> captured = ArgumentCaptor.forClass(CreatePayoutRequest.class);
        verify(requests).quoteForMerchant(any(), captured.capture());
        assertThat(captured.getValue().getMerchantTransactionId()).startsWith("RETRY-");
        assertThat(captured.getValue().getMerchantTransactionId().length()).isLessThanOrEqualTo(64);
    }

    @Test
    void mapsTheFailedPayoutsFieldsOntoTheRetryRequestAndSetsTheQuotedCharges() {
        Payout payout = failedNotSentPayout();
        payout.setBankId(9L);
        Merchant merchant = arrangeSuccessfulLookupsFor(payout);

        PayoutRequestResponse response = service.retry(payout.getPublicId());

        ArgumentCaptor<CreatePayoutRequest> quoted = ArgumentCaptor.forClass(CreatePayoutRequest.class);
        verify(requests).quoteForMerchant(eq(merchant), quoted.capture());
        CreatePayoutRequest request = quoted.getValue();
        assertThat(request.getServiceCode()).isEqualTo("payouts");
        assertThat(request.getPayoutAccountIdentifier()).isEqualTo("700333");
        assertThat(request.getMethod()).isEqualTo("mpesa_till");
        assertThat(request.getRecipientIdentifier()).isEqualTo("0712345678");
        assertThat(request.getRecipientName()).isEqualTo("Jane Doe");
        assertThat(request.getAmount()).isEqualByComparingTo("100.00");
        assertThat(request.getCurrency()).isEqualTo("KES");
        assertThat(request.getReference()).isEqualTo("invoice-1");
        assertThat(request.getBankCode()).isEqualTo("068");
        assertThat(request.getAccountReference()).isEqualTo("ref-1");
        assertThat(request.getPayoutId()).isNull();
        assertThat(request.getType()).isEqualTo(PayoutType.PAYOUT);

        ArgumentCaptor<CreatePayoutRequest> created = ArgumentCaptor.forClass(CreatePayoutRequest.class);
        verify(requests).createForMerchant(eq(merchant), created.capture());
        assertThat(created.getValue().getQuotedCustomerCharges()).isEqualByComparingTo("5.00");
        assertThat(created.getValue().getQuotedMerchantCharges()).isEqualByComparingTo("2.00");
        assertThat(response.getMerchantTransactionId()).startsWith("RETRY-");
    }

    @Test
    void aPayoutWithNoBankIdNeverLooksUpABank() {
        Payout payout = failedNotSentPayout();
        payout.setBankId(null);
        arrangeSuccessfulLookupsFor(payout);

        service.retry(payout.getPublicId());

        verifyNoInteractions(banks);
        ArgumentCaptor<CreatePayoutRequest> captured = ArgumentCaptor.forClass(CreatePayoutRequest.class);
        verify(requests).quoteForMerchant(any(), captured.capture());
        assertThat(captured.getValue().getBankCode()).isNull();
    }

    /** Arranges every repository lookup PayoutRetryService needs to retry this payout successfully. */
    private Merchant arrangeSuccessfulLookupsFor(Payout payout) {
        when(payouts.findByPublicId(payout.getPublicId())).thenReturn(Optional.of(payout));
        Merchant merchant = new Merchant();
        merchant.setId(payout.getMerchantId());
        when(merchants.findById(payout.getMerchantId())).thenReturn(Optional.of(merchant));
        MerchantService merchantService = new MerchantService();
        merchantService.setServiceCode("payouts");
        when(services.findById(payout.getMerchantServiceId())).thenReturn(Optional.of(merchantService));
        PayoutAccount account = new PayoutAccount();
        account.setIdentifier("700333");
        when(accounts.findById(payout.getPayoutAccountId())).thenReturn(Optional.of(account));
        if (payout.getBankId() != null) {
            Bank bank = new Bank();
            bank.setBankCode("068");
            when(banks.findById(payout.getBankId())).thenReturn(Optional.of(bank));
        }
        when(requests.quoteForMerchant(any(), any())).thenReturn(ChargeCalculationResult.builder()
                .customerCharges(new BigDecimal("5.00")).merchantCharges(new BigDecimal("2.00")).build());
        when(requests.createForMerchant(any(), any())).thenReturn(
                new PayoutRequestResponse(UUID.randomUUID(), "RETRY-merchant-1-abcd1234", PayoutStatus.PENDING));
        return merchant;
    }
}
