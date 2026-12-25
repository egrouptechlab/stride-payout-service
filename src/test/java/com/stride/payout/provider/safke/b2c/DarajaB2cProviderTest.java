package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.safke.reversal.DarajaReversalGateway;
import com.stride.payout.provider.safke.reversal.DarajaReversalPayloadFactory;
import com.stride.payout.provider.safke.reversal.DarajaReversalRequest;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.RejectedPayout;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class DarajaB2cProviderTest {
    private final DarajaB2cAccountResolver accounts = mock(DarajaB2cAccountResolver.class);
    private final DarajaB2cPayloadFactory payloads = mock(DarajaB2cPayloadFactory.class);
    private final DarajaB2cGateway b2cGateway = mock(DarajaB2cGateway.class);
    private final DarajaReversalPayloadFactory reversalPayloads = mock(DarajaReversalPayloadFactory.class);
    private final DarajaReversalGateway reversalGateway = mock(DarajaReversalGateway.class);
    private final DarajaB2cAccount account = mock(DarajaB2cAccount.class);

    @Test
    void sendingDisabledIsIndependentPerType() {
        var enabledForB2cOnly = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, true, false);
        assertThat(enabledForB2cOnly.sendingDisabled(PayoutType.PAYOUT)).isFalse();
        assertThat(enabledForB2cOnly.sendingDisabled(PayoutType.REVERSAL)).isTrue();

        var enabledForReversalOnly = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, false, true);
        assertThat(enabledForReversalOnly.sendingDisabled(PayoutType.PAYOUT)).isTrue();
        assertThat(enabledForReversalOnly.sendingDisabled(PayoutType.REVERSAL)).isFalse();
    }

    private PayoutProviderRequest reversalCommand() {
        PayoutProviderRequest command = new PayoutProviderRequest();
        command.setPayoutId(1L);
        command.setOriginReference("origin-1");
        command.setSourceIdentifier("600000");
        command.setRecipientIdentifier("0712345678");
        command.setAmount(new BigDecimal("100"));
        command.setCurrency("KES");
        command.setPurpose("BUSINESS");
        command.setReference("invoice-1");
        command.setAccountReference("SKE52PAWR9");
        command.setType(PayoutType.REVERSAL);
        return command;
    }

    @Test
    void dispatchesAReversalThroughTheReversalPayloadFactoryAndGateway() {
        var provider = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, true, true);
        PayoutProviderRequest command = reversalCommand();
        DarajaReversalRequest reversalRequest = new DarajaReversalRequest();
        when(accounts.resolve("600000")).thenReturn(account);
        when(reversalPayloads.create(command, account)).thenReturn(reversalRequest);
        when(reversalGateway.submit(reversalRequest, account))
                .thenReturn(DarajaB2cAck.builder().responseCode("0").conversationId("AG_1").build());

        ProviderDispatchResult outcome = provider.dispatch(command);

        assertThat(outcome).isInstanceOf(AcceptedPayout.class);
        verify(payloads, never()).create(any(), any());
        verify(b2cGateway, never()).submit(any(), any());
    }

    @Test
    void rejectsAReversalTransactionDarajaReportsAsAlreadyReversed() {
        var provider = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, true, true);
        PayoutProviderRequest command = reversalCommand();
        DarajaReversalRequest reversalRequest = new DarajaReversalRequest();
        when(accounts.resolve("600000")).thenReturn(account);
        when(reversalPayloads.create(command, account)).thenReturn(reversalRequest);
        when(reversalGateway.submit(reversalRequest, account)).thenReturn(DarajaB2cAck.builder()
                .responseCode("R000001").responseDescription("transaction already reversed").build());

        ProviderDispatchResult outcome = provider.dispatch(command);

        assertThat(outcome).isInstanceOf(RejectedPayout.class);
    }

    @Test
    void dispatchThrowsProviderDisabledExceptionWhenReversalSendingIsDisabledEvenIfB2cIsNot() {
        var provider = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, true, false);

        assertThatThrownBy(() -> provider.dispatch(reversalCommand()))
                .isInstanceOf(ProviderDisabledException.class);
        verify(reversalPayloads, never()).create(any(), any());
    }

    @Test
    void sendsATillOrPaybillPaymentThroughB2bNotB2c() {
        var provider = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, true, false);
        PayoutProviderRequest command = reversalCommand();
        command.setType(PayoutType.PLATFORM_PAYMENT);
        command.setDestinationType("PAYBILL");
        command.setRecipientIdentifier("888880");
        DarajaB2bRequest b2bRequest = new DarajaB2bRequest();
        when(accounts.resolve("600000")).thenReturn(account);
        when(payloads.createB2b(command, account)).thenReturn(b2bRequest);
        when(b2cGateway.submitB2b(b2bRequest, account))
                .thenReturn(DarajaB2cAck.builder().responseCode("0").conversationId("AG_2").build());

        ProviderDispatchResult outcome = provider.dispatch(command);

        assertThat(outcome).isInstanceOf(AcceptedPayout.class);
        verify(payloads, never()).create(any(), any());
        verify(b2cGateway, never()).submit(any(), any());
    }

    private ILoggingEvent replyLogFor(DarajaB2cAck acknowledgement) {
        var provider = new DarajaB2cProvider(accounts, payloads, b2cGateway, reversalPayloads,
                reversalGateway, true, true);
        PayoutProviderRequest command = reversalCommand();
        DarajaReversalRequest reversalRequest = new DarajaReversalRequest();
        when(accounts.resolve("600000")).thenReturn(account);
        when(reversalPayloads.create(command, account)).thenReturn(reversalRequest);
        when(reversalGateway.submit(reversalRequest, account)).thenReturn(acknowledgement);
        Logger logger = (Logger) LoggerFactory.getLogger(DarajaB2cProvider.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            provider.dispatch(command);
        } finally {
            logger.detachAppender(logs);
        }
        return logs.list.stream().filter(e -> e.getFormattedMessage().startsWith("[Daraja][Reply]"))
                .findFirst().orElseThrow();
    }

    @Test
    void aRefusalIsLoggedAsRefusedNotAsQueued() {
        ILoggingEvent reply = replyLogFor(DarajaB2cAck.builder().responseCode("HTTP_403")
                .responseDescription("provider rejected request").build());

        assertThat(reply.getLevel()).isEqualTo(Level.WARN);
        assertThat(reply.getFormattedMessage()).contains("refused").contains("responseCode=HTTP_403")
                .doesNotContain("queued");
    }

    @Test
    void anAcceptedRequestIsLoggedAsQueued() {
        ILoggingEvent reply = replyLogFor(DarajaB2cAck.builder().responseCode("0").conversationId("AG_1").build());

        assertThat(reply.getLevel()).isEqualTo(Level.INFO);
        assertThat(reply.getFormattedMessage()).contains("queued").contains("conversationId=AG_1");
    }
}
