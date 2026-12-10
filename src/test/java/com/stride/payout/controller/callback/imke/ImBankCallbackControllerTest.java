package com.stride.payout.controller.callback.imke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.imbank.callback.ImBankCallbackAdapter;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.payout.service.callback.ProviderInboundMessageRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ImBankCallbackControllerTest {
    private final ImBankCallbackAdapter adapter = mock(ImBankCallbackAdapter.class);
    private final PayoutCallbackService callbacks = mock(PayoutCallbackService.class);
    private final ProviderInboundMessageRecorder recorder = mock(ProviderInboundMessageRecorder.class);

    private final ImBankCallbackController controller =
            new ImBankCallbackController(adapter, callbacks, recorder);

    @Test
    void capturesTheFullBodyEvenWhenItIsTooLongToParse() {
        String tooLong = "x".repeat(65_537);
        when(adapter.normalizeResult("")).thenReturn(ProviderCallbackResult.builder()
                .outcome(ProviderCallbackOutcome.UNKNOWN).build());
        controller.receiveCallback(tooLong);
        verify(recorder).recordUnconditionally("IM_KE", "I&M payment callback", tooLong);
        verify(adapter).normalizeResult(""); // the parser still gets the truncated-to-empty body
    }

    @Test
    void stillAcksTheCallbackWhenCaptureItselfFailsAndReturnsNoId() {
        when(recorder.recordUnconditionally("IM_KE", "I&M payment callback", "body")).thenReturn(null);
        var result = ProviderCallbackResult.builder()
                .providerCorrelationId("REF1").outcome(ProviderCallbackOutcome.SUCCESS).build();
        when(adapter.normalizeResult("body")).thenReturn(result);

        var response = controller.receiveCallback("body");

        verify(callbacks).receiveByCorrelation(null, "body", result);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
