package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;

import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DarajaB2cProviderTest {
    private final DarajaB2cAccount account = account();

    private final PayoutProviderRequest command = command();

    private DarajaB2cProvider provider(DarajaB2cGateway gateway) {
        return new DarajaB2cProvider(source -> account, new DarajaB2cPayloadFactory(), gateway);
    }

    private DarajaB2cAccount account() {
        var settings = new DarajaB2cAccountSettings();
        settings.setShortcode("600000");
        settings.setInitiatorName("initiator");
        settings.setSecurityCredential("encrypted");
        settings.setResultUrl("https://example.test/result");
        settings.setTimeoutUrl("https://example.test/timeout");
        settings.setCommandIds(Map.of("BUSINESS", "BusinessPayment"));
        return new DarajaB2cAccount(settings);
    }

    private PayoutProviderRequest command() {
        var command = new PayoutProviderRequest();
        command.setPayoutId(1);
        command.setOriginReference("local-1");
        command.setSourceIdentifier("600000");
        command.setRecipientIdentifier("254712345678");
        command.setAmount(new BigDecimal("100.00"));
        command.setCurrency("KES");
        command.setPurpose("BUSINESS");
        command.setReference("reference");
        return command;
    }

    @Nested
    @DisplayName("Safaricom's acceptance acknowledgement is recorded as accepted, never as settled")
    class Acknowledgement {
        @Test
        void acceptedAckIsNotMistakenForSettlement() {
            var provider = provider((request, settings) -> DarajaB2cAck.builder().responseCode("0").responseDescription("Queued").conversationId("conversation-1").originatorConversationId("origin-1").build());
            assertThat(provider.dispatch(command)).isEqualTo(new AcceptedPayout("conversation-1"));
        }
    }

    @Nested
    @DisplayName("A definite rejection stays rejected while a transport timeout or an empty acknowledgement is uncertain")
    class Failures {
        @Test
        void definiteRejectionAndTransportTimeoutRemainDifferent() {
            var rejected = provider((request, settings) -> DarajaB2cAck.builder().responseCode("1").responseDescription("Rejected").build());
            assertThat(rejected.dispatch(command)).isInstanceOf(RejectedPayout.class);
            var uncertain = provider((request, settings) -> { throw new DarajaTransportException(new java.net.SocketTimeoutException()); });
            assertThat(uncertain.dispatch(command)).isInstanceOf(UncertainPayout.class);
            assertThat(provider((request, settings) -> DarajaB2cAck.builder().build()).dispatch(command))
                    .isInstanceOf(UncertainPayout.class);
        }
    }
}
