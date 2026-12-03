package com.stride.payout.service;

import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.SettledPayout;
import com.stride.payout.provider.spi.UncertainPayout;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.PayoutCharge;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.util.UuidV7Generator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Commits payout creation, attempt claims, and provider responses in separate short transactions.
 * The dispatch coordinator calls the provider only between these transactions. Terminal outcomes
 * raise consumer result events in the transaction that changes the payout status.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutPersistenceService {
    static final String STALE_CALL = "STALE_CALL";

    private final PayoutRepository payouts;
    private final PayoutAttemptRepository attempts;
    private final PayoutChargeRepository payoutCharges;
    private final Clock clock;
    private final PayoutOutcomePublisher outcomes;

    /**
     * Commits the payout, fee snapshots, and first attempt before the provider call. The unique
     * merchant origin reference makes concurrent creations converge on one stored request.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PreparedPayout create(PayoutCreationCommand command) {
        Payout payout = createPayout(command);
        persistChargeSnapshots(payout, command);
        PayoutAttempt attempt = createFirstAttempt(payout, command);
        return buildPreparedPayout(payout, attempt, command);
    }

    private Payout createPayout(PayoutCreationCommand command) {
        Payout payout = new Payout();
        applyRequestIdentity(payout, command);
        applyDestination(payout, command.getEvent(), command.getDestination());
        applyPaymentDetails(payout, command);
        setStatus(payout, PayoutStatus.PENDING);
        return payouts.saveAndFlush(payout);
    }

    private void applyRequestIdentity(Payout payout, PayoutCreationCommand command) {
        var event = command.getEvent();
        payout.setPublicId(event.getPayoutId() != null ? event.getPayoutId() : UuidV7Generator.generate());
        payout.setMerchantId(event.getMerchantId());
        payout.setMerchantServiceId(event.getMerchantServiceId());
        payout.setMerchantTransactionReference(event.getOriginReference());
        payout.setRequestSha256(command.getFingerprint());
        payout.setPayoutAccountId(event.getPayoutAccountId());
    }

    private void applyDestination(Payout payout, PayoutRequestedEvent event, PayoutDestination destination) {
        payout.setDestinationType(destination.getDestinationType());
        payout.setDestinationAccount(destination.getRecipientIdentifier());
        payout.setRecipientName(event.getRecipientName());
        payout.setDestinationReference(destination.getDestinationReference());
        payout.setBankId(destination.getBankId());
    }

    private void applyPaymentDetails(Payout payout, PayoutCreationCommand command) {
        var event = command.getEvent();
        var chargeResult = command.getChargeResult();
        payout.setAmount(event.getAmount());
        payout.setCustomerCharges(chargeResult.getCustomerCharges());
        payout.setMerchantCharges(chargeResult.getMerchantCharges());
        payout.setCurrency(event.getCurrency());
        payout.setDescription(event.getReference());
        payout.setPaymentPurpose(command.getDestination().getPurpose());
        payout.setDeliveryMethod(command.getDestination().getDeliveryMethod());
        payout.setChannel(event.getChannel() == null ? "SYSTEM" : event.getChannel());
    }

    private void persistChargeSnapshots(Payout payout, PayoutCreationCommand command) {
        command.getChargeResult().getResolvedCharges().stream()
                .map(charge -> toPayoutCharge(payout, charge))
                .forEach(payoutCharges::save);
    }

    private PayoutCharge toPayoutCharge(Payout payout, ResolvedCharge resolved) {
        PayoutCharge charge = new PayoutCharge();
        charge.setPayoutId(payout.getId());
        charge.setChargeTypeId(resolved.getChargeTypeId());
        charge.setMerchantServiceChargeId(resolved.getMerchantServiceChargeId());
        charge.setFeePlanId(resolved.getFeePlanId());
        charge.setBaseAmount(resolved.getBaseAmount());
        charge.setAmount(resolved.getAmount());
        charge.setPaidBy(resolved.getPaidBy());
        charge.setPayeeRef(resolved.getPayeeRef());
        charge.setLedgerAccountCode(resolved.getLedgerAccountCode());
        return charge;
    }

    private PayoutAttempt createFirstAttempt(Payout payout, PayoutCreationCommand command) {
        PayoutAttempt attempt = new PayoutAttempt();
        attempt.setPayoutId(payout.getId());
        attempt.setAttemptNumber(1);
        attempt.setProviderCode(command.getRoute().getProviderCode());
        attempt.setSourceAccountId(command.getEvent().getPayoutAccountId());
        attempt.setState(PayoutAttemptState.PREPARED);
        if ("API".equals(command.getEvent().getChannel())) {
            // Truncated so the column cannot round it past "now" and delay the immediate send.
            attempt.setNextAttemptAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS));
        }
        return attempts.saveAndFlush(attempt);
    }

    private PreparedPayout buildPreparedPayout(Payout payout, PayoutAttempt attempt, PayoutCreationCommand command) {
        var route = command.getRoute();
        var recipientAmount = payout.getAmount().subtract(payout.getCustomerCharges());
        return new PreparedPayout(payout.getId(), attempt.getId(), route.getProviderCode(),
                route.getSourceIdentifier(), recipientAmount);
    }

    /**
     * Claims a prepared attempt exactly once; false means another delivery already claimed it.
     * The caller must not call the provider after a false result.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(Long attemptId) {
        return attempts.claim(attemptId, PayoutAttemptState.PREPARED, PayoutAttemptState.CALLING,
                LocalDateTime.now(clock)) == 1;
    }

    /** The worker's claim on a due row it owns; false means another worker has it. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimDue(Long attemptId) {
        return attempts.claimDue(attemptId, PayoutAttemptState.PREPARED, PayoutAttemptState.CALLING,
                LocalDateTime.now(clock)) == 1;
    }

    /** Marks a worker call abandoned since before the cutoff as unknown. It is never resent. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markStale(Long attemptId, LocalDateTime cutoff) {
        PayoutAttempt attempt = findAttemptForUpdate(attemptId);
        if (attempt.getState() != PayoutAttemptState.CALLING || !attempt.getStartedAt().isBefore(cutoff)) return;
        Payout payout = findPayoutForUpdate(attempt.getPayoutId());
        attempt.setState(PayoutAttemptState.UNKNOWN);
        attempt.setResponseCode(STALE_CALL);
        attempt.setResponseDescription("No reply was recorded for this call");
        setStatus(payout, PayoutStatus.UNKNOWN);
        ManualIntervention.report(payout.getId(), attempt.getProviderCode(),
                attempt.getProviderCorrelationId(), "STALE_CALL");
    }

    /** Saves a service-chosen provider reference while the claimed attempt is still unsent. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void assignReference(Long payoutId, Long attemptId, String reference) {
        findAttemptForUpdate(attemptId).setProviderCorrelationId(reference);
        findPayoutForUpdate(payoutId).setProviderRequestId(reference);
    }

    /**
     * Returns an unsent claim to PREPARED only after the provider adapter proves no payout request
     * was sent. A timeout after submission stays uncertain and is never released here.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseUnsent(Long attemptId) {
        attempts.findByIdForUpdate(attemptId).ifPresent(attempt -> {
            if (attempt.getState() == PayoutAttemptState.CALLING) {
                attempt.setState(PayoutAttemptState.PREPARED);
                attempt.setStartedAt(null);
            }
        });
    }

    /**
     * Saves the provider's immediate answer against a claimed attempt. Acceptance waits for a
     * callback; uncertainty leaves the payout unresolved; definite settlement or rejection emits
     * a terminal result after this transaction commits.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long payoutId, Long attemptId, ProviderDispatchResult result) {
        PayoutAttempt attempt = findAttemptForUpdate(attemptId);
        Payout payout = findPayoutForUpdate(payoutId);
        if (!isCallingAttempt(payoutId, attemptId, attempt) && !acceptsLateResult(payout, attempt, result)) {
            return;
        }
        attempt.setRespondedAt(LocalDateTime.now(clock));
        recordResult(payout, attempt, result);
        outcomes.publishFinalResult(payout);
    }

    private PayoutAttempt findAttemptForUpdate(Long attemptId) {
        return attempts.findByIdForUpdate(attemptId).orElseThrow();
    }

    private Payout findPayoutForUpdate(Long payoutId) {
        return payouts.findByIdForUpdate(payoutId).orElseThrow();
    }

    /**
     * A reply that arrives after the crash sweep is still real evidence. It is recorded unless a
     * callback has since quarantined the payout.
     */
    private boolean acceptsLateResult(Payout payout, PayoutAttempt attempt, ProviderDispatchResult result) {
        return attempt.getState() == PayoutAttemptState.UNKNOWN
                && STALE_CALL.equals(attempt.getResponseCode())
                && !"AMOUNT_MISMATCH".equals(payout.getResultCode())
                && !(result instanceof UncertainPayout);
    }

    private boolean isCallingAttempt(Long payoutId, Long attemptId, PayoutAttempt attempt) {
        if (attempt.getState() == PayoutAttemptState.CALLING) return true;
        log.warn("[Payout][StaleResult] Provider reply discarded because the attempt is no longer waiting "
                + "for one (a callback or recovery got there first). Check the payout status if this is "
                + "unexpected. payoutId={}, attemptId={}, attemptState={}",
                payoutId, attemptId, attempt.getState());
        return false;
    }

    private void recordResult(Payout payout, PayoutAttempt attempt, ProviderDispatchResult result) {
        if (result instanceof AcceptedPayout accepted) {
            recordAccepted(payout, attempt, accepted);
        } else if (result instanceof SettledPayout settled) {
            recordSettled(payout, attempt, settled);
        } else if (result instanceof RejectedPayout rejected) {
            recordRejected(payout, attempt, rejected);
        } else if (result instanceof UncertainPayout uncertain) {
            recordUnknown(payout, attempt, uncertain);
        }
    }

    private void recordAccepted(Payout payout, PayoutAttempt attempt, AcceptedPayout accepted) {
        attempt.setState(PayoutAttemptState.ACCEPTED);
        attempt.setProviderCorrelationId(accepted.getProviderCorrelationId());
        payout.setProviderRequestId(accepted.getProviderCorrelationId());
        payout.setSubmittedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.SUBMITTED);
        log.info("[Payout][Accepted] Provider accepted the request; money is not confirmed yet, waiting for "
                + "the callback. payoutId={}, attemptId={}, reference={}",
                payout.getId(), attempt.getId(), accepted.getProviderCorrelationId());
    }

    private void recordSettled(Payout payout, PayoutAttempt attempt, SettledPayout settled) {
        attempt.setState(PayoutAttemptState.SETTLED);
        attempt.setProviderTransactionId(settled.getProviderTransactionId());
        payout.setProviderTransactionId(settled.getProviderTransactionId());
        payout.setCompletedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.SUCCESS);
        log.info("[Payout][Success] Provider confirmed payment; payout is SUCCESS. payoutId={}, attemptId={}",
                payout.getId(), attempt.getId());
    }

    private void recordRejected(Payout payout, PayoutAttempt attempt, RejectedPayout rejected) {
        attempt.setState(PayoutAttemptState.REJECTED);
        attempt.setResponseCode(rejected.getCode());
        attempt.setResponseDescription(rejected.getDescription());
        payout.setResultCode(rejected.getCode());
        payout.setResultDescription(rejected.getDescription());
        payout.setCompletedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.FAILED);
        log.warn("[Payout][Rejected] Payout is FAILED: the payment request was refused. Look up the code; the "
                + "description is in payout_request.result_description. payoutId={}, attemptId={}, providerCode={}, code={}",
                payout.getId(), attempt.getId(), attempt.getProviderCode(), rejected.getCode());
    }

    private void recordUnknown(Payout payout, PayoutAttempt attempt, UncertainPayout uncertain) {
        attempt.setState(PayoutAttemptState.UNKNOWN);
        attempt.setResponseDescription(uncertain.getReason());
        setStatus(payout, PayoutStatus.UNKNOWN);
        log.warn("[Payout][Unknown] Outcome unclear; payout is UNKNOWN and will not be resent until "
                + "confirmed with the provider. payoutId={}, attemptId={}, providerCode={}, reason={}",
                payout.getId(), attempt.getId(), attempt.getProviderCode(), uncertain.getReason());
        ManualIntervention.report(payout.getId(), attempt.getProviderCode(),
                attempt.getProviderCorrelationId(), "OUTCOME_UNKNOWN");
    }

    private void setStatus(Payout payout, PayoutStatus status) {
        payout.setStatus(status);
        payout.setStatusDescription(status.description());
    }
}
