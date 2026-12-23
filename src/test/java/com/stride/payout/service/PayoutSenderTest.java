package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.service.callback.PayoutCallbackPersistenceService;
import java.math.BigDecimal;
import java.net.SocketException;
import org.junit.jupiter.api.Test;

class PayoutSenderTest {
    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);
    private final PayoutCallbackPersistenceService callbacks = mock(PayoutCallbackPersistenceService.class);
    private final PayoutSender sender = new PayoutSender(persistence, callbacks);
    private final PayoutProvider provider = mock(PayoutProvider.class);
    private final PreparedPayout prepared = new PreparedPayout(5L, 7L, "SAF_KE", "600000", new BigDecimal("100.00"));
    private final Long accountId = 3L;

    @Test
    void sendDoesNotContactTheProviderWhenItIsDisabledForTheCommandsType() {
        PayoutProviderRequest command = new PayoutProviderRequest();
        command.setType(PayoutType.REVERSAL);
        when(provider.sendingDisabled(PayoutType.REVERSAL)).thenReturn(true);

        assertThatThrownBy(() -> sender.send(provider, prepared, command, accountId))
                .isInstanceOf(PayoutNotSentException.class)
                .hasCauseInstanceOf(ProviderDisabledException.class);
        verify(provider, never()).dispatch(any());
    }

    @Test
    void sendTreatsAProviderDisabledExceptionFromDispatchItselfAsNotSent() {
        PayoutProviderRequest command = new PayoutProviderRequest();
        command.setType(PayoutType.REVERSAL);
        when(provider.sendingDisabled(PayoutType.REVERSAL)).thenReturn(false);
        when(provider.dispatch(command)).thenThrow(new ProviderDisabledException("SAF_KE"));

        assertThatThrownBy(() -> sender.send(provider, prepared, command, accountId))
                .isInstanceOf(PayoutNotSentException.class)
                .hasCauseInstanceOf(ProviderDisabledException.class);
        verify(persistence, never()).record(any(), any(), any());
    }

    @Test
    void sendTreatsAPreDispatchFailureSuchAsAFailedSignInAsNotSentRatherThanUnknown() {
        PayoutProviderRequest command = new PayoutProviderRequest();
        command.setType(PayoutType.PAYOUT);
        when(provider.sendingDisabled(PayoutType.PAYOUT)).thenReturn(false);
        when(provider.dispatch(command))
                .thenThrow(new PreDispatchException(new SocketException("Connection reset")));

        assertThatThrownBy(() -> sender.send(provider, prepared, command, accountId))
                .isInstanceOf(PayoutNotSentException.class)
                .hasCauseInstanceOf(PreDispatchException.class);
        verify(persistence, never()).record(any(), any(), any());
    }
}
