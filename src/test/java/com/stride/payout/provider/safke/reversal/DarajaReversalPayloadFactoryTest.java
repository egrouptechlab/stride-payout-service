package com.stride.payout.provider.safke.reversal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.safke.b2c.DarajaB2cAccount;
import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DarajaReversalPayloadFactoryTest {
    private final DarajaReversalPayloadFactory factory = new DarajaReversalPayloadFactory();

    private PayoutProviderRequest reversalCommand(String accountReference) {
        PayoutProviderRequest command = new PayoutProviderRequest();
        command.setPayoutId(1L);
        command.setOriginReference("origin-1");
        command.setSourceIdentifier("600000");
        command.setRecipientIdentifier("0712345678");
        command.setAmount(new BigDecimal("100"));
        command.setCurrency("KES");
        command.setPurpose("BUSINESS");
        command.setReference("invoice-1");
        command.setAccountReference(accountReference);
        command.setType(PayoutType.REVERSAL);
        return command;
    }

    private DarajaB2cAccount accountWithReversalUrls() {
        DarajaB2cAccountSettings settings = new DarajaB2cAccountSettings();
        settings.setShortcode("600000");
        settings.setInitiatorName("initiator");
        settings.setSecurityCredential("credential");
        settings.setResultUrl("https://example.com/result");
        settings.setTimeoutUrl("https://example.com/timeout");
        settings.setReversalResultUrl("https://example.com/reversal-result");
        settings.setReversalTimeoutUrl("https://example.com/reversal-timeout");
        settings.setCommandIds(Map.of());
        return new DarajaB2cAccount(settings);
    }

    @Test
    void mapsACommandIntoDarajasTransactionReversalShape() {
        PayoutProviderRequest command = reversalCommand("SKE52PAWR9");
        DarajaB2cAccount account = accountWithReversalUrls();

        DarajaReversalRequest request = factory.create(command, account);

        assertThat(request.getCommandId()).isEqualTo("TransactionReversal");
        assertThat(request.getReceiverIdentifierType()).isEqualTo("11");
        assertThat(request.getTransactionId()).isEqualTo("SKE52PAWR9");
        assertThat(request.getReceiverParty()).isEqualTo(account.getShortcode());
        assertThat(request.getInitiator()).isEqualTo(account.getInitiatorName());
        assertThat(request.getSecurityCredential()).isEqualTo(account.getSecurityCredential());
        assertThat(request.getResultUrl()).isEqualTo(account.getReversalResultUrl());
        assertThat(request.getQueueTimeOutUrl()).isEqualTo(account.getReversalTimeoutUrl());
    }

    @Test
    void rejectsACommandWithNoAccountReference() {
        PayoutProviderRequest command = reversalCommand(null);

        assertThatThrownBy(() -> factory.create(command, accountWithReversalUrls()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
