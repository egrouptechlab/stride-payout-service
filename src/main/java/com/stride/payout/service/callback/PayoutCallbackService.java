package com.stride.payout.service.callback;

import com.stride.payout.provider.spi.ProviderCallbackResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stores a provider callback before applying its payout result. A duplicate payload is safe to
 * acknowledge only when its hash already exists for the same account and message type; other
 * database failures propagate so the provider can retry delivery.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutCallbackService {
    private static final String RESULT_MESSAGE_TYPE = "RESULT";
    private final PayoutCallbackPersistenceService persistence;

    /**
     * Resolves the source account from the provider's correlation ID, for a callback whose URL
     * carries no account of its own, then stores and applies it as usual. A correlation ID that
     * doesn't match any attempt yet is rejected with 404 so the provider retries delivery, rather
     * than guessing an account or silently dropping the result.
     */
    public void receiveByCorrelation(Long inboundMessageId, String rawPayload, ProviderCallbackResult result) {
        Long accountId = persistence.resolveSourceAccountId(result.getProviderCorrelationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "no payout attempt found yet for this correlation id"));
        receive(inboundMessageId, accountId, rawPayload, result);
    }

    /**
     * Stores the normalized result before acknowledging the provider. A duplicate payload is
     * safe to acknowledge only when the same account and message hash were committed earlier.
     */
    public void receive(Long inboundMessageId, Long accountId, String rawPayload, ProviderCallbackResult result) {
        log.info("[PayoutCallback][Received] Provider result received. accountId={}, reference={}, "
                + "outcome={}, code={}",
                accountId, result.getProviderCorrelationId(), result.getOutcome(), result.getResultCode());
        try {
            persistence.persist(accountId, RESULT_MESSAGE_TYPE, rawPayload, result);
        } catch (DataIntegrityViolationException duplicateOrError) {
            if (!persistence.isDuplicate(accountId, RESULT_MESSAGE_TYPE, rawPayload)) throw duplicateOrError;
            log.info("[PayoutCallback][Duplicate] Same callback was already stored; not storing it again. "
                    + "accountId={}, reference={}",
                    accountId, result.getProviderCorrelationId());
        }
        if (result.getProviderCorrelationId() != null) {
            persistence.applyUnmatched(inboundMessageId, accountId, result.getProviderCorrelationId());
        } else {
            log.warn("[PayoutCallback][NoReference] Callback stored but has no provider reference or status we "
                    + "can read, so no payout was updated. Check the provider message format. accountId={}, "
                    + "code={}",
                    accountId, result.getResultCode());
        }
    }
}
