package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.finance.FinanceReservationClient;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Payout;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodRegistry;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.service.callback.PayoutCallbackPersistenceService;
import com.stride.payout.util.DigestUtils;
import com.stride.payout.util.PayoutRequestFingerprint;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Creates or replays a payout by merchant origin reference, then submits its first attempt to the
 * selected provider. A matching replay may finish an unsent attempt, while an accepted or
 * uncertain attempt is never submitted again. A failure known to happen before provider contact
 * releases its claim for retry. Provider HTTP runs outside persistence transactions so a slow
 * response does not hold database locks.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutDispatchService {
    private final PayoutRequestValidator validator;
    private final PayoutEligibilityResolver eligibility;
    private final PayoutChargeResolver charges;
    private final PayoutPersistenceService persistence;
    private final PayoutCallbackPersistenceService callbacks;
    private final PayoutRepository payouts;
    private final PayoutAttemptRepository attempts;
    private final PayoutAccountRepository accounts;
    private final PayoutProviderRegistry providers;
    private final PayoutMethodRegistry methods;
    private final FinanceReservationClient reservation;

    /**
     * Processes a Collection message or merchant API request through the same deduplication path.
     * A reused origin reference with different payout details is rejected before provider contact.
     *
     * @throws IllegalArgumentException if the request is invalid or conflicts with an earlier one
     * @throws PreDispatchException if the provider call was not sent and the attempt can be retried
     */
    public void handle(PayoutRequestedEvent event) {
        try {
            validator.validate(event);
            PayoutReplay replay = loadReplay(event);
            PayoutRoute route = replay == null ? eligibility.resolve(event) : routeForReplay(replay);
            PayoutDestination destination = destinationFor(event, route);
            byte[] fingerprint = PayoutRequestFingerprint.fingerprint(event, destination.getRecipientIdentifier());
            PayoutDispatchPlan plan = replay == null
                    ? create(event, destination, fingerprint, route)
                    : new PayoutDispatchPlan(preparedForReplay(replay, fingerprint), destination);
            dispatch(plan.getPrepared(), event, plan.getDestination());
        } catch (IllegalArgumentException invalid) {
            log.warn("[Payout][Invalid] request rejected: merchantId={}, reason={}",
                    event == null ? null : event.getMerchantId(),
                    invalid.getMessage());
            throw invalid;
        }
    }

    private PayoutDestination destinationFor(PayoutRequestedEvent event, PayoutRoute route) {
        return methods.require(route.getProviderCode(), event.getMethod())
                .prepare(new PayoutMethodRequest(event.getRecipientIdentifier(), event.getAmount(),
                        event.getCurrency()), route);
    }

    private PayoutDispatchPlan create(PayoutRequestedEvent event, PayoutDestination destination,
            byte[] fingerprint, PayoutRoute route) {
        providers.require(route.getProviderCode());
        ChargeCalculationResult chargeResult = charges.resolve(event.getMerchantServiceId(), event.getAmount());
        requireRecipientAmount(event, chargeResult);
        return persistOrReplay(new PayoutCreationCommand(event, destination, fingerprint, route, chargeResult));
    }

    private void requireRecipientAmount(PayoutRequestedEvent event, ChargeCalculationResult chargeResult) {
        if (chargeResult.getCustomerCharges().compareTo(event.getAmount()) >= 0) {
            throw new IllegalArgumentException("customer charges must be less than the payout amount");
        }
    }

    private PayoutDispatchPlan persistOrReplay(PayoutCreationCommand command) {
        PayoutRequestedEvent event = command.getEvent();
        try {
            var created = persistence.create(command);
            log.info("[Payout][Created] request committed: payoutId={}, merchantId={}",
                    created.getPayoutId(), event.getMerchantId());
            return new PayoutDispatchPlan(created, command.getDestination());
        } catch (DataIntegrityViolationException collision) {
            PayoutReplay existing = loadReplay(event);
            if (existing == null) throw collision;
            PayoutDestination destination = destinationFor(event, routeForReplay(existing));
            byte[] fingerprint = PayoutRequestFingerprint.fingerprint(event, destination.getRecipientIdentifier());
            PreparedPayout prepared = preparedForReplay(existing, fingerprint);
            log.info("[Payout][Replay] concurrent request already committed: payoutId={}", prepared.getPayoutId());
            return new PayoutDispatchPlan(prepared, destination);
        }
    }

    /**
     * Loads the first attempt and its source for an existing origin reference. The caller checks
     * the request fingerprint against this payout before reusing or claiming its attempt.
     */
    private PayoutReplay loadReplay(PayoutRequestedEvent event) {
        var existing = payouts.findByMerchantIdAndMerchantTransactionReference(
                event.getMerchantId(), event.getOriginReference());
        if (existing.isEmpty()) return null;
        Payout payout = existing.get();
        var attempt = attempts.findByPayoutIdAndAttemptNumber(payout.getId(), 1)
                .orElseThrow(() -> new IllegalStateException("payout has no first attempt"));
        var account = accounts.findById(attempt.getSourceAccountId())
                .orElseThrow(() -> new IllegalStateException("payout source account missing"));
        return new PayoutReplay(payout, attempt, account);
    }

    private PayoutRoute routeForReplay(PayoutReplay replay) {
        return new PayoutRoute(replay.getAccount().getIdentifier(), replay.getAttempt().getProviderCode(),
                replay.getAccount().getAccountType());
    }

    private PreparedPayout preparedForReplay(PayoutReplay replay, byte[] fingerprint) {
        Payout payout = replay.getPayout();
        if (!DigestUtils.matches(payout.getRequestSha256(), fingerprint)) {
            throw new IllegalArgumentException("originReference was reused with different payout details");
        }
        return new PreparedPayout(payout.getId(), replay.getAttempt().getId(),
                replay.getAttempt().getProviderCode(), replay.getAccount().getIdentifier(),
                payout.getAmount().subtract(payout.getCustomerCharges() == null
                        ? java.math.BigDecimal.ZERO : payout.getCustomerCharges()));
    }

    private void dispatch(PreparedPayout prepared, PayoutRequestedEvent event,
                          PayoutDestination destination) {
        var provider = providers.require(prepared.getProviderCode());
        if (!persistence.claim(prepared.getAttemptId())) {
            log.info("[Payout][Duplicate] attempt already claimed: payoutId={}", prepared.getPayoutId());
            reconcileAcceptedAttempt(prepared);
            return;
        }
        try {
            reservation.reserve(prepared.getPayoutId());
        } catch (RuntimeException reserveFailure) {
            persistence.releaseUnsent(prepared.getAttemptId());
            throw reserveFailure;
        }
        var command = providerRequest(prepared, event, destination);
        ProviderDispatchResult outcome = submit(provider, command, prepared.getAttemptId());
        persistence.record(prepared.getPayoutId(), prepared.getAttemptId(), outcome);
        if (outcome instanceof AcceptedPayout accepted) {
            callbacks.applyUnmatched(event.getPayoutAccountId(), accepted.getProviderCorrelationId());
        }
    }

    private void reconcileAcceptedAttempt(PreparedPayout prepared) {
        attempts.findById(prepared.getAttemptId()).ifPresent(attempt -> {
            if (attempt.getProviderCorrelationId() != null) {
                callbacks.applyUnmatched(attempt.getSourceAccountId(), attempt.getProviderCorrelationId());
            }
        });
    }

    private PayoutProviderRequest providerRequest(PreparedPayout prepared, PayoutRequestedEvent event,
                                                 PayoutDestination destination) {
        PayoutProviderRequest request = new PayoutProviderRequest();
        request.setPayoutId(prepared.getPayoutId());
        request.setOriginReference(event.getOriginReference());
        request.setSourceIdentifier(prepared.getSourceIdentifier());
        request.setRecipientIdentifier(destination.getRecipientIdentifier());
        request.setAmount(prepared.getRecipientAmount());
        request.setCurrency(event.getCurrency());
        request.setPurpose(destination.getPurpose());
        request.setReference(event.getReference());
        return request;
    }

    /**
     * Converts provider outcomes into retry-safe states. Only a proven pre-dispatch failure
     * releases the claim; a transport exception after contact may have moved funds already.
     */
    private ProviderDispatchResult submit(com.stride.payout.provider.spi.PayoutProvider provider, PayoutProviderRequest command,
                                      Long attemptId) {
        try {
            return provider.dispatch(command);
        } catch (PreDispatchException unsent) {
            persistence.releaseUnsent(attemptId);
            log.warn("[Payout][Retryable] provider request not sent: payoutId={}", command.getPayoutId());
            throw unsent;
        } catch (IllegalArgumentException invalid) {
            log.warn("[Payout][Rejected] local provider validation failed: payoutId={}, reason={}",
                    command.getPayoutId(), invalid.getMessage());
            return new RejectedPayout("LOCAL_VALIDATION", "Invalid payout request or configuration");
        } catch (RuntimeException unknown) {
            log.error("[Payout][Unknown] provider call outcome unavailable: payoutId={}, errorType={}",
                    command.getPayoutId(), unknown.getClass().getSimpleName());
            return new UncertainPayout("provider call outcome unavailable");
        }
    }
}
