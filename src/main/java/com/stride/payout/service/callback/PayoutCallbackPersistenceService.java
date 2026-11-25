package com.stride.payout.service.callback;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.payout.util.DigestUtils;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists a deduplicated callback summary before attempting to change payout state. A callback
 * may arrive before the provider acknowledgement supplies its correlation ID; unmatched rows
 * remain available for replay once the attempt is linked. State changes and terminal result
 * events commit together.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutCallbackPersistenceService {
    private final ProviderPayoutCallbackRepository callbacks;
    private final PayoutAttemptRepository attempts;
    private final PayoutRepository payouts;
    private final ObjectMapper json;
    private final Clock clock;
    private final PayoutOutcomePublisher outcomes;

    /**
     * Commits an inbox row before attempting to match its provider correlation to an attempt.
     * The stored JSON is a redacted summary; the raw body is retained only as a SHA-256 digest.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void persist(Long accountId, String type, String rawPayload, ProviderCallbackResult result) {
        ProviderPayoutCallback callback = new ProviderPayoutCallback();
        callback.setPayoutAccountId(accountId);
        callback.setMessageType(type);
        callback.setProviderRequestId(result.getProviderCorrelationId());
        callback.setProviderTransactionId(result.getProviderTransactionId());
        callback.setResultCode(result.getResultCode());
        callback.setPayload(safeSummary(result));
        callback.setPayloadSha256(DigestUtils.sha256(rawPayload));
        callback.setDecision("UNMATCHED");
        callbacks.saveAndFlush(callback);
    }

    public boolean isDuplicate(Long accountId, String type, String rawPayload) {
        return callbacks.existsByPayoutAccountIdAndMessageTypeAndPayloadSha256(
                accountId, type, DigestUtils.sha256(rawPayload));
    }

    /**
     * Matches pending results by source account and provider correlation ID. Historical non-result
     * callback rows are ignored. Once terminal, later results do not raise another event.
     */
    @Transactional
    public void applyUnmatched(Long accountId, String correlationId) {
        var candidate = attempts.findBySourceAccountIdAndProviderCorrelationId(accountId, correlationId);
        if (candidate.isEmpty()) {
            log.info("[PayoutCallback][Unmatched] awaiting acknowledgement: accountId={}", accountId);
            return;
        }
        PayoutAttempt attempt = attempts.findByIdForUpdate(candidate.get().getId()).orElseThrow();
        Payout payout = payouts.findByIdForUpdate(attempt.getPayoutId()).orElseThrow();
        var pending = callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(
                accountId, correlationId, "UNMATCHED");
        for (ProviderPayoutCallback callback : pending) {
            callback.setPayoutId(payout.getId());
            boolean applied = applyResult(payout, attempt, callback);
            callback.setDecision(applied ? "APPLIED" : "IGNORED");
            if (applied) outcomes.publishFinalResult(payout);
        }
    }

    private boolean applyResult(Payout payout, PayoutAttempt attempt, ProviderPayoutCallback callback) {
        if (!"RESULT".equals(callback.getMessageType())) return false;
        if (!attempt.getState().canApplyResult()) return false;
        if ("AMOUNT_MISMATCH".equals(payout.getResultCode())) {
            callback.setReasonCode("AMOUNT_MISMATCH");
            log.warn("[PayoutCallback][Quarantined] reconciliation required: payoutId={}", payout.getId());
            return false;
        }
        if ("0".equals(callback.getResultCode())) {
            applySuccess(payout, attempt, callback);
        } else {
            applyFailure(payout, attempt, callback);
        }
        return true;
    }

    private void applySuccess(Payout payout, PayoutAttempt attempt, ProviderPayoutCallback callback) {
        BigDecimal expectedAmount = recipientAmount(payout);
        BigDecimal reportedAmount = callbackAmount(callback);
        if (reportedAmount == null || reportedAmount.compareTo(expectedAmount) != 0) {
            retainUnknownAmountMismatch(payout, attempt, callback, expectedAmount, reportedAmount);
            return;
        }

        attempt.setState(PayoutAttemptState.SETTLED);
        attempt.setProviderTransactionId(callback.getProviderTransactionId());
        payout.setProviderTransactionId(callback.getProviderTransactionId());
        payout.setResultCode(null);
        payout.setResultDescription(null);
        payout.setCompletedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.SUCCESS);
        log.info("[PayoutCallback][Success] payout settled: payoutId={}", payout.getId());
    }

    private BigDecimal recipientAmount(Payout payout) {
        BigDecimal customerCharges = payout.getCustomerCharges() == null
                ? BigDecimal.ZERO : payout.getCustomerCharges();
        return payout.getAmount().subtract(customerCharges);
    }

    private void retainUnknownAmountMismatch(Payout payout, PayoutAttempt attempt,
            ProviderPayoutCallback callback, BigDecimal expectedAmount, BigDecimal reportedAmount) {
        callback.setReasonCode("AMOUNT_MISMATCH");
        attempt.setState(PayoutAttemptState.UNKNOWN);
        attempt.setResponseDescription("Provider success amount did not match requested disbursement");
        payout.setResultCode("AMOUNT_MISMATCH");
        payout.setResultDescription("Provider success amount requires manual reconciliation");
        setStatus(payout, PayoutStatus.UNKNOWN);
        log.error("[PayoutCallback][AmountMismatch] provider amount differs: payoutId={}, expected={}, reported={}",
                payout.getId(), expectedAmount, reportedAmount);
    }

    private void applyFailure(Payout payout, PayoutAttempt attempt, ProviderPayoutCallback callback) {
        attempt.setState(PayoutAttemptState.REJECTED);
        attempt.setResponseCode(callback.getResultCode());
        payout.setResultCode(callback.getResultCode());
        payout.setCompletedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.FAILED);
        log.warn("[PayoutCallback][Failed] provider result: payoutId={}, code={}",
                payout.getId(), callback.getResultCode());
    }

    private void setStatus(Payout payout, PayoutStatus status) {
        payout.setStatus(status);
        payout.setStatusDescription(status.description());
    }

    private String safeSummary(ProviderCallbackResult result) {
        try {
            Map<String, Object> summary = new HashMap<>();
            summary.put("outcome", result.getOutcome().name());
            summary.put("correlationId", result.getProviderCorrelationId());
            summary.put("amount", result.getAmount());
            return json.writeValueAsString(summary);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("callback summary could not be serialized", exception);
        }
    }

    private BigDecimal callbackAmount(ProviderPayoutCallback callback) {
        try {
            var amount = json.readTree(callback.getPayload()).get("amount");
            return amount == null || amount.isNull() ? null : amount.decimalValue();
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("stored callback summary could not be parsed", exception);
        }
    }
}
