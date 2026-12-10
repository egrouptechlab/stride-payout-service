package com.stride.payout.controller.callback.imke;

import com.stride.payout.provider.imbank.callback.ImBankCallbackAdapter;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.payout.service.callback.ProviderInboundMessageRecorder;
import com.stride.shared.util.FailureSummary;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Receives I&M payment result callbacks. Like Daraja's ResultURL, the URL carries no account: the
 * source account is resolved from the bankReferenceId in the body. Unlike Daraja, the body is
 * stored before answering, so I&M redelivers when it can't be: 404 while no attempt carries the
 * reference yet, 500 when storing fails.
 */
@RestController
@RequiredArgsConstructor
@Slf4j
@RequestMapping("/callbacks/imke/payment")
public class ImBankCallbackController {
    private static final int MAX_BODY_LENGTH = 65_536;
    private final ImBankCallbackAdapter adapter;
    private final PayoutCallbackService callbacks;
    private final ProviderInboundMessageRecorder recorder;

    @RequestMapping(value = "/confirmation", method = {RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<Map<String, String>> receiveCallback(@RequestBody(required = false) String body) {
        String payload = body == null ? "" : body;
        Long inboundMessageId = recorder.recordUnconditionally("IM_KE", "I&M payment callback", payload);
        var result = adapter.normalizeResult(payload.length() > MAX_BODY_LENGTH ? "" : payload);
        if (result.getProviderCorrelationId() == null) {
            log.warn("[ImBankCallback][Dropped] Callback has no bankReferenceId and status we can read, so it "
                    + "can't be matched to a payout and is not stored. Check the I&M message format.");
            return ResponseEntity.ok(Map.of("status", "OK", "message", "Callback received"));
        }
        try {
            callbacks.receiveByCorrelation(inboundMessageId, payload, result);
        } catch (ResponseStatusException unmatched) {
            log.warn("[ImBankCallback][Unmatched] No payout attempt carries this reference yet; answered {} so "
                    + "I&M delivers it again. reference={}",
                    unmatched.getStatusCode().value(), result.getProviderCorrelationId());
            return ResponseEntity.status(unmatched.getStatusCode()).build();
        } catch (RuntimeException failure) {
            log.error("[ImBankCallback][StoreFailed] Callback could not be processed; answered 500. If the payout "
                    + "stays unresolved, confirm the result with I&M. reference={}, failure={}",
                    result.getProviderCorrelationId(), FailureSummary.of(failure));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return ResponseEntity.ok(Map.of("status", "OK", "message", "Callback received"));
    }
}
