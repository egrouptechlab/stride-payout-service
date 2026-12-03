package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DarajaB2cPayloadTest {
    private final ObjectMapper json = new ObjectMapper();

    private DarajaB2cAccount account(Map<String, String> commands) {
        var settings = new DarajaB2cAccountSettings();
        settings.setShortcode("600000");
        settings.setInitiatorName("initiator");
        settings.setSecurityCredential("encrypted-secret");
        settings.setResultUrl("https://example.test/result");
        settings.setTimeoutUrl("https://example.test/timeout");
        settings.setCommandIds(commands);
        return new DarajaB2cAccount(settings);
    }

    private PayoutProviderRequest command(String recipient, String purpose, String reference) {
        var command = new PayoutProviderRequest();
        command.setPayoutId(7);
        command.setOriginReference("local-7");
        command.setSourceIdentifier("600000");
        command.setRecipientIdentifier(recipient);
        command.setAmount(new BigDecimal("100.00"));
        command.setCurrency("KES");
        command.setPurpose(purpose);
        command.setReference(reference);
        return command;
    }

    @Nested
    @DisplayName("The B2C payload carries the purpose's configured CommandID, and neither it, the account nor the command prints the secret or recipient")
    class Payload {
        @Test
        void createsProviderPayloadWithConfiguredPurposeAndNoSecretInToString() throws Exception {
            var account = account(Map.of("BUSINESS", "BusinessPayment", "SALARY", "SalaryPayment"));
            var command = command("+254712345678", "SALARY", "invoice-7");

            var payload = new DarajaB2cPayloadFactory().create(command, account);
            var tree = json.readTree(json.writeValueAsString(payload));
            assertThat(tree.get("CommandID").asText()).isEqualTo("SalaryPayment");
            assertThat(tree.get("PartyB").asText()).isEqualTo("254712345678");
            assertThat(tree.get("Amount").asLong()).isEqualTo(100);
            assertThat(tree.get("QueueTimeOutURL").asText()).isEqualTo("https://example.test/timeout");
            assertThat(payload.toString()).doesNotContain("encrypted-secret", "254712345678");
            assertThat(account.toString()).doesNotContain("encrypted-secret");
            assertThat(command.toString()).doesNotContain("254712345678");
        }
    }

    @Nested
    @DisplayName("A purpose with no configured CommandID is refused before the network call")
    class UnsupportedPurpose {
        @Test
        void rejectsUnsupportedPurposeBeforeNetworkCall() {
            var account = account(Map.of("BUSINESS", "BusinessPayment"));
            var command = command("254712345678", "PROMOTION", "ref");
            assertThatThrownBy(() -> new DarajaB2cPayloadFactory().create(command, account))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unsupported Daraja purpose");
        }
    }
}
