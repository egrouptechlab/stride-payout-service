package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Payout;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodRegistry;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.provider.spi.PayoutRoute;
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
    private final PayoutSender sender;
    private final PayoutDispatchWorker worker;

    /**
     * Processes a Collection message or merchant API request through the same deduplication path.
     * A reused origin reference with different payout details is rejected before provider contact.
     *
     * @throws IllegalArgumentException if the request is invalid or conflicts with an earlier one
     * @throws PreDispatchException if the provider call was not sent and the attempt can be retried
     * @throws ProviderDisabledException if a new or unsent payout's provider is switched off
     */
    public void handle(PayoutRequestedEvent event) {
        PayoutDispatchPlan plan = prepare(event);
        dispatch(plan.getPrepared(), event, plan.getDestination());
    }

    /** Validates and then creates the payout, or reuses the one already saved for this request. */
    private PayoutDispatchPlan prepare(PayoutRequestedEvent event) {
        try {
            validator.validate(event);
            PayoutReplay replay = loadReplay(event);
            PayoutRoute route = replay == null ? eligibility.resolve(event) : routeForReplay(replay);
            if (replay == null) requireSendingEnabled(providers.require(route.getProviderCode()));
            PayoutDestination destination = destinationFor(event, route);
            byte[] fingerprint = PayoutRequestFingerprint.fingerprint(event, destination);
            return replay == null
                    ? create(event, destination, fingerprint, route)
                    : new PayoutDispatchPlan(preparedForReplay(replay, fingerprint), destination);
        } catch (IllegalArgumentException invalid) {
            log.warn("[Payout][Invalid] Request refused before anything was saved or sent; the caller must "
                    + "correct it. merchantId={}, originReference={}, reason={}",
                    event == null ? null : event.getMerchantId(),
                    event == null ? null : event.getOriginReference(), invalid.getMessage());
            throw invalid;
        }
    }

    /** Stops a new payout before anything is saved. */
    private void requireSendingEnabled(PayoutProvider provider) {
        if (provider.sendingDisabled()) {
            log.warn("[Payout][ProviderDisabled] New payout refused and not saved because its provider is "
                    + "switched off; enable the provider and submit again. providerCode={}",
                    provider.code());
            throw new ProviderDisabledException(provider.code());
        }
    }

    /**
     * Accepts a merchant API request without waiting for Finance or the provider. A new payout is
     * saved and handed to the dispatch worker; a replay only verifies that the request is unchanged.
     * Handing over a replay is harmless because the worker claims only attempts that are due.
     *
     * @throws IllegalArgumentException if the request is invalid or conflicts with an earlier one
     * @throws ProviderDisabledException if a new payout's provider is switched off
     */
    public void accept(PayoutRequestedEvent event) {
        worker.dispatchNow(prepare(event).getPrepared().getAttemptId());
    }

    private PayoutDestination destinationFor(PayoutRequestedEvent event, PayoutRoute route) {
        return methods.require(route.getProviderCode(), event.getMethod())
                .prepare(methodRequest(event), route);
    }

    private PayoutMethodRequest methodRequest(PayoutRequestedEvent event) {
        return PayoutMethodRequest.builder()
                .recipientIdentifier(event.getRecipientIdentifier())
                .amount(event.getAmount())
                .currency(event.getCurrency())
                .method(event.getMethod())
                .recipientName(event.getRecipientName())
                .bankCode(event.getBankCode())
                .accountReference(event.getAccountReference())
                .build();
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
            log.info("[Payout][Created] Payout saved, not yet sent. payoutId={}, merchantId={}, "
                    + "originReference={}",
                    created.getPayoutId(), event.getMerchantId(), event.getOriginReference());
            return new PayoutDispatchPlan(created, command.getDestination());
        } catch (DataIntegrityViolationException collision) {
            PayoutReplay existing = loadReplay(event);
            if (existing == null) throw collision;
            PayoutDestination destination = destinationFor(event, routeForReplay(existing));
            byte[] fingerprint = PayoutRequestFingerprint.fingerprint(event, destination);
            PreparedPayout prepared = preparedForReplay(existing, fingerprint);
            log.info("[Payout][Replay] The same request arrived twice at once; reusing the saved payout, no "
                    + "second payout created. payoutId={}",
                    prepared.getPayoutId());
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
            log.info("[Payout][Duplicate] Repeat request ignored for sending: this attempt was already picked "
                    + "up, so it is not paid again. payoutId={}, attemptId={}",
                    prepared.getPayoutId(), prepared.getAttemptId());
            reconcileAcceptedAttempt(prepared);
            return;
        }
        try {
            sender.send(provider, prepared, providerRequest(prepared, event, destination),
                    event.getPayoutAccountId());
        } catch (PayoutNotSentException unsent) {
            persistence.releaseUnsent(prepared.getAttemptId());
            throw unsent.getCause();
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
        request.setDestinationType(destination.getDestinationType());
        request.setBankCode(destination.getBankCode());
        request.setAccountReference(destination.getDestinationReference());
        request.setRecipientName(event.getRecipientName());
        return request;
    }
}
