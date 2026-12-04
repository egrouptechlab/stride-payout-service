package com.stride.payout.provider.imbank.payout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.model.Bank;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.repository.BankRepository;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ImBankMethodHandlerTest {
    private final BankRepository banks = mock(BankRepository.class);

    private final PayoutRoute route = new PayoutRoute("0123456789", "IM_KE", "BANK_ACCOUNT");

    private ImBankMethodHandler handler() {
        var config = new ImBankConfig();
        var account = new ImBankAccountSettings();
        account.setAccountNumber("0123456789");
        config.setAccounts(Map.of("main", account));
        return new ImBankMethodHandler(config, banks);
    }

    private void bank(String code, Long id) {
        var bank = new Bank();
        bank.setId(id);
        bank.setBankCode(code);
        when(banks.findFirstByBankCodeAndStatusOrderByIdAsc(code, "ACTIVE")).thenReturn(Optional.of(bank));
    }

    private PayoutDestination prepare(String method, String recipient, String amount, String name,
                                      String bankCode, String reference) {
        return handler().prepare(request(method, recipient, amount, name, bankCode, reference), route);
    }

    private void rejects(String method, String recipient, String amount, String name, String bankCode,
                         String reference) {
        assertThatThrownBy(() -> prepare(method, recipient, amount, name, bankCode, reference))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private PayoutMethodRequest request(String method, String recipient, String amount, String name,
                                        String bankCode, String reference) {
        return PayoutMethodRequest.builder().recipientIdentifier(recipient).amount(new BigDecimal(amount))
                .currency("KES").method(method).recipientName(name).bankCode(bankCode)
                .accountReference(reference).build();
    }

    @Nested
    @DisplayName("Each I&M method prepares its destination type: M-Pesa phone, till, paybill with account, I&M account and PesaLink")
    class Destinations {
        @Test
        void replayNormalizationDoesNotDependOnCurrentSourceOrBankConfiguration() {
            var handler = new ImBankMethodHandler(new ImBankConfig(), banks);
            var request = request("pesalink", "2044699985", "100", "Jane", "1", null);

            var destination = handler.prepareReplay(request);

            assertThat(destination.getRecipientIdentifier()).isEqualTo("2044699985");
            assertThat(destination.getBankCode()).isEqualTo("01");
            org.mockito.Mockito.verifyNoInteractions(banks);
        }

        @Test
        void preparesEachDestinationType() {
            bank("57", 7L);
            bank("01", 1L);
            assertThat(prepare("mpesa", "0712345678", "100", null, null, null))
                    .extracting(PayoutDestination::getRecipientIdentifier, PayoutDestination::getDestinationType,
                            PayoutDestination::getDeliveryMethod)
                    .containsExactly("+254712345678", "MOBILE_MONEY", "MOBILE_MONEY");
            assertThat(prepare("mpesa_till", "123456", "100", null, null, null))
                    .extracting(PayoutDestination::getDestinationType, PayoutDestination::getDeliveryMethod)
                    .containsExactly("TILL", "B2B");
            assertThat(prepare("mpesa_paybill", "4116125", "100", null, null, "ACC-001"))
                    .extracting(PayoutDestination::getDestinationType, PayoutDestination::getDestinationReference)
                    .containsExactly("PAYBILL", "ACC-001");
            assertThat(prepare("im_account", "2044699985", "100", "Jane Doe", null, null))
                    .extracting(PayoutDestination::getDestinationType, PayoutDestination::getDeliveryMethod,
                            PayoutDestination::getBankId, PayoutDestination::getBankCode)
                    .containsExactly("BANK_ACCOUNT", null, 7L, "57");
            assertThat(prepare("pesalink", "2044699985", "999999", "Jane Doe", "1", null))
                    .extracting(PayoutDestination::getDeliveryMethod, PayoutDestination::getBankId,
                            PayoutDestination::getBankCode)
                    .containsExactly("PESALINK", 1L, "01");
        }
    }

    @Nested
    @DisplayName("Malformed destinations, unknown or wrong bank codes, over-limit or fractional amounts and an unconfigured source account are refused before anything is saved")
    class InvalidRequests {
        @Test
        void rejectsInvalidRequests() {
            bank("57", 7L);
            bank("01", 1L);
            rejects("mpesa_paybill", "4116125", "100", null, null, null);
            rejects("mpesa_till", "12AB", "100", null, null, null);
            rejects("im_account", "123456789012345678901", "100", "Jane", null, null);
            rejects("im_account", "2044699985", "100", " ", null, null);
            rejects("pesalink", "2044699985", "100", "Jane", "57", null);
            rejects("pesalink", "2044699985", "100", "Jane", "99", null);
            rejects("pesalink", "2044699985", "1000000", "Jane", "01", null);
            rejects("mpesa", "0712345678", "100.50", null, null, null);
        }

        @Test
        void rejectsAnUnconfiguredSourceAccount() {
            assertThatThrownBy(() -> handler().prepare(request("mpesa", "0712345678", "100", null, null, null),
                    new PayoutRoute("999", "IM_KE", "BANK_ACCOUNT"))).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
