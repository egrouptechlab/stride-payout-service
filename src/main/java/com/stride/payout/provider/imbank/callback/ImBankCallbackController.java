package com.stride.payout.provider.imbank.callback;

import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.service.callback.PayoutCallbackService;
import com.stride.shared.util.FailureSummary;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives I&M result callbacks. I&M does not sign them, so the secret in the path is the only
 * authentication; the path must never be logged. Every authenticated body is stored and
 * acknowledged, and a storage failure returns 500 so the bank can deliver it again.
 */
@RestController
@RequiredArgsConstructor
@Slf4j
@RequestMapping("/callbacks/imbank/{payoutAccountId}/{secret}")
public class ImBankCallbackController {
    private static final int MAX_BODY_LENGTH = 65_536;
    private final ImBankConfig config;
    private final PayoutAccountRepository accounts;
    private final ImBankCallbackAdapter adapter;
    private final PayoutCallbackService callbacks;

    @RequestMapping(method = {RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<Map<String, String>> receive(@PathVariable Long payoutAccountId,
                                                       @PathVariable String secret,
                                                       @RequestBody(required = false) String body) {
        if (!authentic(payoutAccountId, secret)) {
            log.warn("[ImBankCallback][Unauthorised] Callback rejected with 404: wrong secret, or no I&M account "
                    + "with a valid callback secret for this payout account. accountId={}",
                    payoutAccountId);
            return ResponseEntity.notFound().build();
        }
        String payload = body == null ? "" : body;
        try {
            callbacks.receive(payoutAccountId, payload,
                    adapter.normalizeResult(payload.length() > MAX_BODY_LENGTH ? "" : payload));
        } catch (RuntimeException failure) {
            log.error("[ImBankCallback][StoreFailed] Callback could not be processed; answered 500. If the payout "
                    + "stays unresolved, confirm the result with I&M. accountId={}, failure={}",
                    payoutAccountId, FailureSummary.of(failure));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return ResponseEntity.ok(Map.of("status", "OK", "message", "Callback received"));
    }

    private boolean authentic(Long payoutAccountId, String secret) {
        ImBankAccountSettings settings = accounts.findById(payoutAccountId)
                .map(account -> config.findByAccountNumber(account.getIdentifier()))
                .orElse(null);
        if (settings == null || settings.getCallbackSecret() == null || settings.getCallbackSecret().length() < ImBankConfig.MIN_SECRET_LENGTH) {
            return false;
        }
        return MessageDigest.isEqual(settings.getCallbackSecret().getBytes(StandardCharsets.UTF_8),
                secret.getBytes(StandardCharsets.UTF_8));
    }
}
