package com.stride.payout.controller.callback.safke;

import lombok.extern.slf4j.Slf4j;
import com.stride.payout.provider.safke.callback.DarajaB2cCallbackAdapter;
import com.stride.payout.provider.safke.callback.DarajaCallbackAck;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.shared.util.FailureSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives Daraja B2C ResultURL confirmations. The adapter translates the provider payload and
 * the callback service stores it before this controller acknowledges delivery.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/safke/b2c/{accountId}")
public class DarajaB2cCallbackController {
    private final DarajaB2cCallbackAdapter adapter;
    private final PayoutCallbackService callbacks;

    /**
     * Accepts only a ResultURL JSON body for the configured account. The response is returned
     * after the callback service stores or recognizes the result as a committed duplicate.
     */
    @PostMapping(value = "/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DarajaCallbackAck confirm(@PathVariable long accountId, @RequestBody String body) {
        try {
            callbacks.receive(accountId, body, adapter.result(body));
        } catch (RuntimeException failure) {
            log.warn("[DarajaB2cCallback][NotAccepted] Daraja result was not processed and an error was "
                    + "returned. If the payout stays unresolved, confirm the result with Safaricom. accountId={}, "
                    + "failure={}",
                    accountId, FailureSummary.of(failure));
            throw failure;
        }
        return new DarajaCallbackAck(0, "Accepted");
    }
}
