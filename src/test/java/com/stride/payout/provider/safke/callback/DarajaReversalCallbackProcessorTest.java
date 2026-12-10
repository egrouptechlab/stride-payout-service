package com.stride.payout.provider.safke.callback;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.payout.service.callback.ProviderInboundMessageRecorder;
import org.junit.jupiter.api.Test;

class DarajaReversalCallbackProcessorTest {
    private final DarajaReversalCallbackAdapter adapter = mock(DarajaReversalCallbackAdapter.class);
    private final PayoutCallbackService callbacks = mock(PayoutCallbackService.class);
    private final ProviderInboundMessageRecorder recorder = mock(ProviderInboundMessageRecorder.class);

    private final DarajaReversalCallbackProcessor processor =
            new DarajaReversalCallbackProcessor(adapter, callbacks, recorder);

    private final ProviderCallbackResult result = ProviderCallbackResult.builder()
            .providerCorrelationId("C1").outcome(ProviderCallbackOutcome.SUCCESS).build();

    @Test
    void capturesTheRawBodyBeforeAttemptingToParseIt() {
        when(adapter.normalizeResult("{not valid json")).thenThrow(new IllegalArgumentException("bad json"));
        processor.processCallback("{not valid json");
        verify(recorder).recordUnconditionally("SAF_KE", "Daraja Reversal callback", "{not valid json");
        verifyNoInteractions(callbacks);
    }

    @Test
    void passesTheCapturedRowIdThroughOnASuccessfulMatch() {
        when(recorder.recordUnconditionally("SAF_KE", "Daraja Reversal callback", "body")).thenReturn(42L);
        when(adapter.normalizeResult("body")).thenReturn(result);
        processor.processCallback("body");
        verify(callbacks).receiveByCorrelation(42L, "body", result);
    }

    @Test
    void stillProcessesTheCallbackWhenCaptureItselfFailsAndReturnsNoId() {
        when(recorder.recordUnconditionally("SAF_KE", "Daraja Reversal callback", "body")).thenReturn(null);
        when(adapter.normalizeResult("body")).thenReturn(result);
        processor.processCallback("body");
        verify(callbacks).receiveByCorrelation(null, "body", result);
    }
}
