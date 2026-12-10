package com.stride.payout.provider.safke.callback;

import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.payout.service.callback.ProviderInboundMessageRecorder;
import com.stride.shared.util.FailureSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Parses and applies a Daraja reversal ResultURL body off the request thread, after the controller
 * has already acknowledged Safaricom. Nothing here can change the HTTP response any more, so every
 * failure must be caught and logged here, or it is lost.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DarajaReversalCallbackProcessor {
    private final DarajaReversalCallbackAdapter adapter;
    private final PayoutCallbackService callbacks;
    private final ProviderInboundMessageRecorder recorder;

    @Async
    public void processCallback(String body) {
        Long inboundMessageId = recorder.recordUnconditionally("SAF_KE", "Daraja Reversal callback", body);
        ProviderCallbackResult result;
        try {
            result = adapter.normalizeResult(body);
        } catch (IllegalArgumentException | ResponseStatusException invalid) {
            log.warn("[DarajaReversalCallback][Dropped] Callback could not be understood and is not stored; "
                    + "nothing will be retried for it. If Safaricom reports this reversal as settled, reconcile "
                    + "it by hand. failure={}",
                    FailureSummary.of(invalid));
            return;
        }
        try {
            callbacks.receiveByCorrelation(inboundMessageId, body, result);
        } catch (RuntimeException failure) {
            log.warn("[DarajaReversalCallback][NotAccepted] Daraja result was not processed. Safaricom was "
                    + "already acknowledged, so nothing will retry it from here; if the payout stays unresolved, "
                    + "confirm the result with Safaricom. correlationId={}, failure={}",
                    result.getProviderCorrelationId(), FailureSummary.of(failure));
        }
    }
}
