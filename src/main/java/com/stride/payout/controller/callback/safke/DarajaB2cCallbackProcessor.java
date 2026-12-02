package com.stride.payout.controller.callback.safke;

import com.stride.payout.provider.safke.callback.DarajaB2cCallbackAdapter;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.shared.util.FailureSummary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Parses and applies a Daraja ResultURL body off the request thread, after the controller has
 * already acknowledged Safaricom. Nothing here can change the HTTP response any more, so every
 * failure must be caught and logged here, or it is lost.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DarajaB2cCallbackProcessor {
    private final DarajaB2cCallbackAdapter adapter;
    private final PayoutCallbackService callbacks;

    @Async
    public void process(String body) {
        ProviderCallbackResult result;
        try {
            result = adapter.result(body);
        } catch (IllegalArgumentException | ResponseStatusException invalid) {
            log.warn("[DarajaB2cCallback][Dropped] Callback could not be understood and is not stored; nothing "
                    + "will be retried for it. If Safaricom reports this payout as paid, reconcile it by hand. "
                    + "failure={}",
                    FailureSummary.of(invalid));
            return;
        }
        try {
            callbacks.receiveByCorrelation(body, result);
        } catch (Exception failure) {
            log.warn("[DarajaB2cCallback][NotAccepted] Daraja result was not processed. Safaricom was already "
                    + "acknowledged, so nothing will retry it from here; if the payout stays unresolved, confirm "
                    + "the result with Safaricom. correlationId={}, failure={}",
                    result.getProviderCorrelationId(), FailureSummary.of(failure));
        }
    }
}
