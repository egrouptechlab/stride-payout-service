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
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.util.UuidV7Generator;
import java.time.Clock;
import java.time.LocalDateTime;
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
        return preparedPayout(payout, attempt, command);
    }

    private Payout createPayout(PayoutCreationCommand command) {
        var event = command.getEvent();
        var chargeResult = command.getChargeResult();
        Payout payout = new Payout();
        payout.setPublicId(UuidV7Generator.generate());
        payout.setMerchantId(event.getMerchantId());
        payout.setMerchantServiceId(event.getMerchantServiceId());
        payout.setMerchantTransactionReference(event.getOriginReference());
        payout.setRequestSha256(command.getFingerprint());
        payout.setPayoutAccountId(event.getPayoutAccountId());
        payout.setDestinationType(command.getDestination().getDestinationType());
        payout.setDestinationAccount(command.getDestination().getRecipientIdentifier());
        payout.setRecipientName(event.getRecipientName());
        payout.setAmount(event.getAmount());
        payout.setCustomerCharges(chargeResult.getCustomerCharges());
        payout.setMerchantCharges(chargeResult.getMerchantCharges());
        payout.setCurrency(event.getCurrency());
        payout.setDescription(event.getReference());
        payout.setPaymentPurpose(command.getDestination().getPurpose());
        payout.setDeliveryMethod(command.getDestination().getDeliveryMethod());
        payout.setChannel(event.getChannel() == null ? "SYSTEM" : event.getChannel());
        setStatus(payout, PayoutStatus.PENDING);
        return payouts.saveAndFlush(payout);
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
        return attempts.saveAndFlush(attempt);
    }

    private PreparedPayout preparedPayout(Payout payout, PayoutAttempt attempt, PayoutCreationCommand command) {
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
        if (!isCallingAttempt(payoutId, attemptId, attempt)) {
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

    private boolean isCallingAttempt(Long payoutId, Long attemptId, PayoutAttempt attempt) {
        if (attempt.getState() == PayoutAttemptState.CALLING) return true;
        log.warn("[Payout][StaleResult] dispatch result ignored: payoutId={}, attemptId={}, state={}",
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
        log.info("[Payout][Accepted] awaiting callback: payoutId={}, attemptId={}", payout.getId(), attempt.getId());
    }

    private void recordSettled(Payout payout, PayoutAttempt attempt, SettledPayout settled) {
        attempt.setState(PayoutAttemptState.SETTLED);
        attempt.setProviderTransactionId(settled.getProviderTransactionId());
        payout.setProviderTransactionId(settled.getProviderTransactionId());
        payout.setCompletedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.SUCCESS);
        log.info("[Payout][Success] provider settled: payoutId={}, attemptId={}", payout.getId(), attempt.getId());
    }

    private void recordRejected(Payout payout, PayoutAttempt attempt, RejectedPayout rejected) {
        attempt.setState(PayoutAttemptState.REJECTED);
        attempt.setResponseCode(rejected.getCode());
        attempt.setResponseDescription(rejected.getDescription());
        payout.setResultCode(rejected.getCode());
        payout.setResultDescription(rejected.getDescription());
        payout.setCompletedAt(LocalDateTime.now(clock));
        setStatus(payout, PayoutStatus.FAILED);
        log.warn("[Payout][Rejected] provider rejected: payoutId={}, attemptId={}, code={}",
                payout.getId(), attempt.getId(), rejected.getCode());
    }

    private void recordUnknown(Payout payout, PayoutAttempt attempt, UncertainPayout uncertain) {
        attempt.setState(PayoutAttemptState.UNKNOWN);
        attempt.setResponseDescription(uncertain.getReason());
        setStatus(payout, PayoutStatus.UNKNOWN);
        log.warn("[Payout][Unknown] reconciliation required: payoutId={}, attemptId={}",
                payout.getId(), attempt.getId());
    }

    private void setStatus(Payout payout, PayoutStatus status) {
        payout.setStatus(status);
        payout.setStatusDescription(status.description());
    }
}
