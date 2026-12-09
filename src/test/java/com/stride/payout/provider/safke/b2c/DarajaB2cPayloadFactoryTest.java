package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DarajaB2cPayloadFactoryTest {
    private final DarajaB2cPayloadFactory factory = new DarajaB2cPayloadFactory();

    private DarajaB2cAccount account() {
        DarajaB2cAccountSettings settings = new DarajaB2cAccountSettings();
        settings.setShortcode("600000");
        settings.setInitiatorName("initiator");
        settings.setSecurityCredential("credential");
        settings.setResultUrl("https://example.com/result");
        settings.setTimeoutUrl("https://example.com/timeout");
        settings.setCommandIds(Map.of("BUSINESS", "BusinessPayment"));
        return new DarajaB2cAccount(settings);
    }

    private PayoutProviderRequest command(String destinationType) {
        PayoutProviderRequest command = new PayoutProviderRequest();
        command.setPayoutId(1L);
        command.setOriginReference("origin-1");
        command.setSourceIdentifier("600000");
        command.setRecipientIdentifier("888880");
        command.setAmount(new BigDecimal("1500"));
        command.setCurrency("KES");
        command.setPurpose("BUSINESS");
        command.setReference("Invoice 2026-0042");
        command.setDestinationType(destinationType);
        command.setType(PayoutType.PLATFORM_PAYMENT);
        return command;
    }

    @Test
    void paysAPaybillIntoTheAccountItNames() {
        PayoutProviderRequest command = command("PAYBILL");
        command.setAccountReference("ACC-001");

        DarajaB2bRequest request = factory.createB2b(command, account());

        assertThat(request.getCommandId()).isEqualTo("BusinessPayBill");
        assertThat(request.getPartyA()).isEqualTo("600000");
        assertThat(request.getPartyB()).isEqualTo("888880");
        assertThat(request.getAccountReference()).isEqualTo("ACC-001");
        assertThat(request.getAmount()).isEqualTo(1500L);
        assertThat(request.getSenderIdentifierType()).isEqualTo("4");
        assertThat(request.getReceiverIdentifierType()).isEqualTo("4");
        assertThat(request.getResultUrl()).isEqualTo("https://example.com/result");
        assertThat(request.getQueueTimeOutUrl()).isEqualTo("https://example.com/timeout");
    }

    @Test
    void paysATillAsBuyGoodsWithTheReferenceCutToDarajasLimit() {
        DarajaB2bRequest request = factory.createB2b(command("TILL"), account());

        assertThat(request.getCommandId()).isEqualTo("BusinessBuyGoods");
        assertThat(request.getAccountReference()).isEqualTo("Invoice 2026-");
        assertThat(request.getRemarks()).isEqualTo("Invoice 2026-0042");
    }

    @Test
    void refusesAPaybillWithNoAccountAndAnyOtherDestination() {
        assertThatThrownBy(() -> factory.createB2b(command("PAYBILL"), account()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> factory.createB2b(command("MOBILE_MONEY"), account()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
