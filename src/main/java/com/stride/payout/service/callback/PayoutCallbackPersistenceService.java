package com.stride.payout.service.callback;

import com.stride.payout.service.ManualIntervention;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.PayoutLifecycle;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.payout.util.DigestUtils;
import com.stride.shared.util.LogContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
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
    private final ProviderInboundMessageRecorder recorder;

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
        callback.setPayload(serializeCallbackSummary(result));
        callback.setPayloadSha256(DigestUtils.sha256(rawPayload));
        callback.setDecision("UNMATCHED");
        callbacks.saveAndFlush(callback);
    }

    public boolean isDuplicate(Long accountId, String type, String rawPayload) {
        return callbacks.existsByPayoutAccountIdAndMessageTypeAndPayloadSha256(
                accountId, type, DigestUtils.sha256(rawPayload));
    }

    /**
     * Looks up the source account for a provider correlation ID, for a callback whose URL carries
     * no account of its own. Empty when no attempt has recorded this correlation ID yet.
     */
    public Optional<Long> resolveSourceAccountId(String correlationId) {
        return attempts.findByProviderCorrelationId(correlationId).map(PayoutAttempt::getSourceAccountId);
    }

    /**
     * Matches pending results by source account and provider correlation ID. Historical non-result
     * callback rows are ignored. Once terminal, later results do not raise another event.
     */
    @Transactional
    public void applyUnmatched(Long inboundMessageId, Long accountId, String correlationId) {
        var candidate = attempts.findBySourceAccountIdAndProviderCorrelationId(accountId, correlationId);
        if (candidate.isEmpty()) {
            log.info("[PayoutCallback][Unmatched] No payout has this reference yet; callback kept and applied "
                    + "once it does. If it never matches, check the reference with the provider. accountId={}, "
                    + "reference={}",
                    accountId, correlationId);
            return;
        }
        PayoutAttempt attempt = attempts.findByIdForUpdate(candidate.get().getId()).orElseThrow();
        Payout payout = payouts.findByIdForUpdate(attempt.getPayoutId()).orElseThrow();
        LogContext.putPayoutId(payout.getId());
        recorder.linkToPayout(inboundMessageId, payout.getId());
        // Logged explicitly (not relying on MDC alone): a Daraja callback is applied off the
        // request thread (see DarajaB2cCallbackProcessor), so this payoutId never reaches that
        // thread's own deferred HTTP log line. This line is the one place both values appear
        // together, so the two can still be joined by hand from [PayoutCallback][Received]'s own
        // reference field.
        log.info("[PayoutCallback][Matched] Callback correlation matched a payout. payoutId={}, reference={}",
                payout.getId(), correlationId);
        applyPendingCallbacks(accountId, correlationId, payout, attempt);
    }

    private void applyPendingCallbacks(Long accountId, String correlationId, Payout payout, PayoutAttempt attempt) {
        var pending = callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(
                accountId, correlationId, "UNMATCHED");
        for (ProviderPayoutCallback callback : pending) {
            callback.setPayoutId(payout.getId());
            boolean applied = applyResult(payout, attempt, callback);
            callback.setDecision(applied ? "APPLIED" : "IGNORED");
            if (applied) {
                outcomes.publishFinalResult(payout);
            } else {
                log.warn("[PayoutCallback][Ignored] Callback did not change the payout (already final, quarantined, "
                        + "or not a definite result). If it contradicts the payout status, reconcile with the "
                        + "provider. payoutId={}, reference={}, attemptState={}, code={}",
                        payout.getId(), correlationId, attempt.getState(), callback.getResultCode());
            }
        }
    }

    private boolean applyResult(Payout payout, PayoutAttempt attempt, ProviderPayoutCallback callback) {
        if (!"RESULT".equals(callback.getMessageType())) return false;
        if (!attempt.getState().canApplyResult()) return false;
        if ("AMOUNT_MISMATCH".equals(payout.getResultCode())) {
            callback.setReasonCode("AMOUNT_MISMATCH");
            log.warn("[PayoutCallback][Quarantined] Payout had an earlier amount mismatch, so this callback is "
                    + "not applied; reconcile by hand. payoutId={}",
                    payout.getId());
            return false;
        }
        ProviderCallbackOutcome outcome = resolveOutcome(callback);
        if (outcome == ProviderCallbackOutcome.SUCCESS) {
            applySuccess(payout, attempt, callback);
        } else if (outcome == ProviderCallbackOutcome.FAILURE) {
            applyFailure(payout, attempt, callback);
        }
        return outcome != ProviderCallbackOutcome.UNKNOWN;
    }

    /** Rows stored without an outcome are Daraja results, where only code zero is success. */
    private ProviderCallbackOutcome resolveOutcome(ProviderPayoutCallback callback) {
        JsonNode outcome = parseSummary(callback).get("outcome");
        if (outcome != null) return ProviderCallbackOutcome.valueOf(outcome.asText());
        return "0".equals(callback.getResultCode())
                ? ProviderCallbackOutcome.SUCCESS
                : ProviderCallbackOutcome.FAILURE;
    }

    private void applySuccess(Payout payout, PayoutAttempt attempt, ProviderPayoutCallback callback) {
        BigDecimal expectedAmount = calculateRecipientAmount(payout);
        BigDecimal reportedAmount = extractCallbackAmount(callback);
        if (isAmountReported(callback)
                && (reportedAmount == null || reportedAmount.compareTo(expectedAmount) != 0)) {
            retainUnknownAmountMismatch(payout, attempt, callback, expectedAmount, reportedAmount);
            return;
        }
        payout.setVerifiedName(extractBeneficiaryName(callback));

        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.SETTLED);
        attempt.setProviderTransactionId(callback.getProviderTransactionId());
        payout.setProviderTransactionId(callback.getProviderTransactionId());
        payout.setResultCode(null);
        payout.setResultDescription(null);
        payout.setCompletedAt(LocalDateTime.now(clock));
        log.info("[PayoutCallback][Success] Callback confirmed payment; payout is SUCCESS. payoutId={}",
                payout.getId());
    }

    private BigDecimal calculateRecipientAmount(Payout payout) {
        BigDecimal customerCharges = payout.getCustomerCharges() == null
                ? BigDecimal.ZERO
                : payout.getCustomerCharges();
        return payout.getAmount().subtract(customerCharges);
    }

    private void retainUnknownAmountMismatch(Payout payout, PayoutAttempt attempt,
            ProviderPayoutCallback callback, BigDecimal expectedAmount, BigDecimal reportedAmount) {
        callback.setReasonCode("AMOUNT_MISMATCH");
        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.UNKNOWN);
        attempt.setResponseDescription("Provider success amount did not match requested disbursement");
        payout.setResultCode("AMOUNT_MISMATCH");
        payout.setResultDescription("Provider success amount requires manual reconciliation");
        log.error("[PayoutCallback][AmountMismatch] Provider reports success but the amount is missing or "
                + "differs from what we sent; payout is UNKNOWN. payoutId={}, expected={}, reported={}",
                payout.getId(), expectedAmount, reportedAmount);
        ManualIntervention.report(payout.getId(), attempt.getProviderCode(),
                attempt.getProviderCorrelationId(), "AMOUNT_MISMATCH");
    }

    private void applyFailure(Payout payout, PayoutAttempt attempt, ProviderPayoutCallback callback) {
        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.REJECTED);
        attempt.setResponseCode(callback.getResultCode());
        payout.setResultCode(callback.getResultCode());
        payout.setResultDescription(extractDescription(callback));
        payout.setCompletedAt(LocalDateTime.now(clock));
        log.warn("[PayoutCallback][Failed] Callback says the payment did not happen; payout is FAILED. "
                + "payoutId={}, code={}",
                payout.getId(), callback.getResultCode());
    }

    private String serializeCallbackSummary(ProviderCallbackResult result) {
        try {
            Map<String, Object> summary = new HashMap<>();
            summary.put("outcome", result.getOutcome().name());
            summary.put("correlationId", result.getProviderCorrelationId());
            summary.put("amount", result.getAmount());
            summary.put("amountReported", result.isAmountReported());
            summary.put("beneficiaryName", result.getBeneficiaryName());
            summary.put("description", result.getDescription());
            return json.writeValueAsString(summary);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("callback summary could not be serialized", exception);
        }
    }

    private BigDecimal extractCallbackAmount(ProviderPayoutCallback callback) {
        JsonNode amount = parseSummary(callback).get("amount");
        return amount == null || amount.isNull() ? null : amount.decimalValue();
    }

    private boolean isAmountReported(ProviderPayoutCallback callback) {
        JsonNode reported = parseSummary(callback).get("amountReported");
        return reported == null || reported.asBoolean();
    }

    private String extractBeneficiaryName(ProviderPayoutCallback callback) {
        JsonNode name = parseSummary(callback).get("beneficiaryName");
        return name == null || name.isNull() ? null : name.asText();
    }

    private String extractDescription(ProviderPayoutCallback callback) {
        JsonNode description = parseSummary(callback).get("description");
        return description == null || description.isNull() ? null : description.asText();
    }

    private JsonNode parseSummary(ProviderPayoutCallback callback) {
        try {
            return json.readTree(callback.getPayload());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("stored callback summary could not be parsed", exception);
        }
    }
}
