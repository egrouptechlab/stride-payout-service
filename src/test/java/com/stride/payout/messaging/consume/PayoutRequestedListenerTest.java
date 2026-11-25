package com.stride.payout.messaging.consume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.stride.payout.service.PayoutDispatchService;
import org.junit.jupiter.api.Test;

class PayoutRequestedListenerTest {
    @Test
    void assignsTrustedSystemChannelInsteadOfMessageSuppliedChannel() {
        PayoutDispatchService dispatch = mock(PayoutDispatchService.class);
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setChannel("API");

        new PayoutRequestedListener(dispatch).onRequested(event);

        assertThat(event.getChannel()).isEqualTo("SYSTEM");
        verify(dispatch).handle(event);
    }
}
