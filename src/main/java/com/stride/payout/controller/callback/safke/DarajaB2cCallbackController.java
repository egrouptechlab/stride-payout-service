package com.stride.payout.controller.callback.safke;

import com.stride.payout.provider.safke.callback.DarajaB2cCallbackProcessor;
import com.stride.payout.provider.safke.callback.DarajaCallbackAck;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives Daraja B2C ResultURL confirmations. Acknowledges immediately and hands the body to
 * {@link DarajaB2cCallbackProcessor} to parse and apply off the request thread: Safaricom only
 * cares about getting its ack back quickly, and nothing past that point can change this response.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/safke/b2c")
public class DarajaB2cCallbackController {
    private final DarajaB2cCallbackProcessor processor;

    @PostMapping(value = "/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DarajaCallbackAck receiveCallback(@RequestBody String body) {
        processor.processCallback(body);
        return new DarajaCallbackAck(0, "Accepted");
    }
}
