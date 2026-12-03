package com.stride.payout.provider.imbank.payout;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ImBankPaymentFactoryTest {
    private final ObjectMapper json = new ObjectMapper();

    private ImBankPayment payment(String type, String recipient, String bankCode, String accountReference) {
        var request = new PayoutProviderRequest();
        request.setSourceIdentifier("0123456789");
        request.setRecipientIdentifier(recipient);
        request.setRecipientName("Jane Doe");
        request.setAmount(new BigDecimal("100.00"));
        request.setReference("INV   1");
        request.setDestinationType(type);
        request.setBankCode(bankCode);
        request.setAccountReference(accountReference);
        var account = new ImBankAccountSettings();
        account.setSenderName("Stride");
        return new ImBankPaymentFactory().create(request, account);
    }

    private String text(ImBankPayment payment) {
        return json.valueToTree(payment.getBody()).toString();
    }

    @Nested
    @DisplayName("Payment bodies follow I&M's documented shape for each destination type")
    class PaymentShape {
        @Test
        void buildsTheDocumentedShapeForEachDestination() {
            var phone = payment("MOBILE_MONEY", "+254712345678", null, null);
            assertThat(phone.getServiceName()).isEqualTo("MpesaPayment");
            assertThat(phone.getAmount()).isEqualTo("100");
            assertThat(text(phone)).contains("\"eventID\":\"MPESA_B2C\"", "\"transAmount\":\"100\"",
                    "\"receiverPartyIdentifier\":\"254712345678\"", "\"commandID\":\"TransferFromBankToCustomer\"",
                    "\"narration\":\"INV 1\"", "\"senderAccountNo\":\"0123456789\"");

            assertThat(text(payment("TILL", "123456", null, null)))
                    .contains("MPESA_B2B_TILL", "FSItoMerchant", "\"receiverPartyIdentifierType\":\"2\"");
            assertThat(text(payment("PAYBILL", "4116125", null, "ACC-001")))
                    .contains("MPESA_B2B_PAYBILL", "FSItoPayBill", "\"receiverPartyAccountReference\":\"ACC-001\"");

            var within = payment("BANK_ACCOUNT", "2044699985", "57", null);
            assertThat(within.getServiceName()).isEqualTo("WithinBankAccountTransfer");
            assertThat(text(within)).contains("FUND_TRF_WIB").doesNotContain("receiverBankCode", "pesalinkpayment");

            var other = payment("BANK_ACCOUNT", "2044699985", "01", null);
            assertThat(other.getServiceName()).isEqualTo("PesalinkPayment");
            assertThat(text(other)).contains("KITS_P2P_A2A", "\"receiverBankCode\":\"01\"", "\"payTo\":\"ACCOUNT\"",
                    "\"receiverAccountFullName\":\"Jane Doe\"");
        }
    }
}
