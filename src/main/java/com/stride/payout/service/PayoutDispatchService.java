package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.exception.PayoutRequestConflictException;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Payout;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodRegistry;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.util.DigestUtils;
import com.stride.payout.util.PayoutRequestFingerprint;
import com.stride.shared.util.LogContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Creates or replays a payout by merchant origin reference, then hands its first attempt to the
 * dispatch worker, which owns sending it to the provider. A matching replay only verifies that the
 * request is unchanged; handing a replay to the worker is harmless because it claims only attempts
 * that are due. Validation and creation run in the caller's thread; provider contact never does.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutDispatchService {
    private final PayoutRequestValidator validator;
    private final PayoutEligibilityResolver eligibility;
    private final PayoutChargeResolver charges;
    private final ProviderTariffResolver tariffs;
    private final PayoutPersistenceService persistence;
    private final PayoutRepository payouts;
    private final PayoutAttemptRepository attempts;
    private final PayoutAccountRepository accounts;
    private final PayoutProviderRegistry providers;
    private final PayoutMethodRegistry methods;
    private final PayoutDispatchWorker worker;

    /**
     * Accepts a merchant API request without waiting for Finance or the provider. A new payout is
     * saved and handed to the dispatch worker; a replay only verifies that the request is unchanged.
     *
     * @throws IllegalArgumentException if the request is invalid or conflicts with an earlier one
     * @throws ProviderDisabledException if a new payout's provider is switched off
     */
    public void accept(PayoutRequestedEvent event) {
        worker.dispatchNow(prepareDispatchPlan(event).getPrepared().getAttemptId());
    }

    /**
     * Prices a request exactly as {@link #accept} would, but saves nothing: a new request is
     * validated, routed and priced without being persisted; a replay returns the charges already
     * stored for it, without re-checking eligibility or the provider.
     *
     * @throws IllegalArgumentException if the request is invalid or conflicts with an earlier one
     * @throws ProviderDisabledException if a new payout's provider is switched off
     */
    public ChargeCalculationResult quote(PayoutRequestedEvent event) {
        return executeWithValidationLogging(event, () -> priceRequest(event).getChargeResult());
    }

    /** Validates and then creates the payout, or reuses the one already saved for this request. */
    private PayoutDispatchPlan prepareDispatchPlan(PayoutRequestedEvent event) {
        return executeWithValidationLogging(event, () -> {
            validator.validateFunding(event);
            PricedPayoutRequest priced = priceRequest(event);
            return priced.getReplay() == null ? create(priced) : preparePayoutReplay(priced);
        });
    }

    /**
     * Reuses the payout already saved for this origin reference. A caller expecting to reuse a
     * different payout ID than the one actually stored is refused: Finance's reservation and this
     * service's record would otherwise disagree about which payout the caller is replaying.
     */
    private PayoutDispatchPlan preparePayoutReplay(PricedPayoutRequest priced) {
        requirePayoutIdMatches(priced.getReplay(), priced.getEvent());
        return new PayoutDispatchPlan(
                buildPreparedReplay(priced.getReplay(), priced.getChargeResult()), priced.getDestination());
    }

    private void requirePayoutIdMatches(PayoutReplay replay, PayoutRequestedEvent event) {
        UUID storedPayoutId = replay.getPayout().getPublicId();
        if (!Objects.equals(storedPayoutId, event.getPayoutId())) {
            log.warn("[Payout][PayoutIdConflict] Replay refused before anything changed; the caller's payoutId "
                    + "does not match the one already stored for this origin reference. merchantId={}, "
                    + "originReference={}, storedPayoutId={}, callerPayoutId={}",
                    event.getMerchantId(), event.getOriginReference(), storedPayoutId, event.getPayoutId());
            throw new PayoutRequestConflictException("PAYOUT_ID_CONFLICT");
        }
    }

    /** Runs a dispatch step, logging and reraising a refusal before anything is saved or sent. */
    private <T> T executeWithValidationLogging(PayoutRequestedEvent event, Supplier<T> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException invalid) {
            log.warn("[Payout][Invalid] Request refused before anything was saved or sent; the caller must "
                    + "correct it. merchantId={}, originReference={}, reason={}",
                    event == null ? null : event.getMerchantId(),
                    event == null ? null : event.getOriginReference(), invalid.getMessage());
            throw invalid;
        }
    }

    /**
     * Validates the request, resolves its route and destination, and prices it, without saving
     * anything. Shared by {@link #prepareDispatchPlan} and {@link #quote} so the two cannot price a request
     * differently.
     */
    private PricedPayoutRequest priceRequest(PayoutRequestedEvent event) {
        validator.validate(event);
        PayoutReplay replay = loadReplay(event);
        PayoutRoute route = replay == null ? eligibility.resolve(event) : buildReplayRoute(replay);
        if (replay == null) requireSendingEnabled(providers.require(route.getProviderCode()), event.getType());
        PayoutDestination destination = replay == null
                ? prepareDestination(event, route) : prepareReplayDestination(event, route);
        byte[] fingerprint = PayoutRequestFingerprint.computeFingerprint(event, destination);
        ChargeCalculationResult chargeResult = replay == null
                ? priceNewRequest(event, route)
                : loadReplayCharges(replay, fingerprint);
        return new PricedPayoutRequest(event, replay, destination, fingerprint, route, chargeResult);
    }

    /** Stops a new payout before anything is saved. */
    private void requireSendingEnabled(PayoutProvider provider, PayoutType type) {
        if (provider.sendingDisabled(type)) {
            log.warn("[Payout][ProviderDisabled] New payout refused and not saved because its provider is "
                    + "switched off; enable the provider and submit again. providerCode={}",
                    provider.providerCode());
            throw new ProviderDisabledException(provider.providerCode());
        }
    }

    private PayoutDestination prepareDestination(PayoutRequestedEvent event, PayoutRoute route) {
        return methods.require(route.getProviderCode(), event.getMethod())
                .prepareDestination(buildMethodRequest(event), route);
    }

    private PayoutDestination prepareReplayDestination(PayoutRequestedEvent event, PayoutRoute route) {
        return methods.require(route.getProviderCode(), event.getMethod())
                .prepareReplayDestination(buildMethodRequest(event));
    }

    private PayoutMethodRequest buildMethodRequest(PayoutRequestedEvent event) {
        return PayoutMethodRequest.builder()
                .recipientIdentifier(event.getRecipientIdentifier())
                .amount(event.getAmount())
                .currency(event.getCurrency())
                .method(event.getMethod())
                .recipientName(event.getRecipientName())
                .bankCode(event.getBankCode())
                .accountReference(event.getAccountReference())
                .type(event.getType())
                .build();
    }

    private PayoutDispatchPlan create(PricedPayoutRequest priced) {
        requireChargesMatchQuote(priced.getEvent(), priced.getChargeResult());
        return persistOrReplay(new PayoutCreationCommand(priced.getEvent(), priced.getDestination(),
                priced.getFingerprint(), priced.getRoute(), priced.getChargeResult()));
    }

    /**
     * Refuses a new payout whose resolved charges no longer match what the caller quoted and
     * reserved against. A fee plan can change between quote and create; nothing is saved when it
     * has.
     */
    private void requireChargesMatchQuote(PayoutRequestedEvent event, ChargeCalculationResult chargeResult) {
        if (chargeResult.getCustomerCharges().compareTo(event.getQuotedCustomerCharges()) != 0
                || chargeResult.getMerchantCharges().compareTo(event.getQuotedMerchantCharges()) != 0) {
            log.warn("[Payout][ChargesChanged] New payout refused and not saved; resolved charges no longer "
                    + "match the quote. merchantId={}, originReference={}, quotedCustomerCharges={}, "
                    + "resolvedCustomerCharges={}, quotedMerchantCharges={}, resolvedMerchantCharges={}",
                    event.getMerchantId(), event.getOriginReference(), event.getQuotedCustomerCharges(),
                    chargeResult.getCustomerCharges(), event.getQuotedMerchantCharges(),
                    chargeResult.getMerchantCharges());
            throw new PayoutRequestConflictException("CHARGES_CHANGED");
        }
    }

    /**
     * Resolves and validates the charges for a request not yet saved: the system charges when
     * {@code applySystemCharges} is on, plus the provider's tariff line when
     * {@code applyProviderCharges} is on. The two flags are independent.
     */
    private ChargeCalculationResult priceNewRequest(PayoutRequestedEvent event, PayoutRoute route) {
        ChargeCalculationResult chargeResult = event.isApplySystemCharges()
                ? resolveCharges(event, route)
                : zeroCharges();
        if (event.isApplyProviderCharges()) {
            chargeResult = addProviderCharge(chargeResult, event, route);
        }
        requireRecipientAmount(event, chargeResult);
        return chargeResult;
    }

    private ChargeCalculationResult addProviderCharge(ChargeCalculationResult chargeResult,
            PayoutRequestedEvent event, PayoutRoute route) {
        PayoutType type = event.getType() == null ? PayoutType.PAYOUT : event.getType();
        return tariffs.resolve(route.getProviderCode(), type, event.getAmount())
                .map(line -> withLine(chargeResult, line))
                .orElse(chargeResult);
    }

    /** The provider's fee is always the merchant's, so it only raises {@code merchantCharges}. */
    private ChargeCalculationResult withLine(ChargeCalculationResult chargeResult, ResolvedCharge line) {
        List<ResolvedCharge> lines = new ArrayList<>(chargeResult.getResolvedCharges());
        lines.add(line);
        return ChargeCalculationResult.builder()
                .customerCharges(chargeResult.getCustomerCharges())
                .merchantCharges(chargeResult.getMerchantCharges().add(line.getAmount()))
                .resolvedCharges(List.copyOf(lines))
                .build();
    }

    /** applySystemCharges false: Finance asked for no system charges, so the fee resolver is never consulted. */
    private ChargeCalculationResult zeroCharges() {
        return ChargeCalculationResult.builder()
                .customerCharges(BigDecimal.ZERO)
                .merchantCharges(BigDecimal.ZERO)
                .resolvedCharges(List.of())
                .build();
    }

    private ChargeCalculationResult resolveCharges(PayoutRequestedEvent event, PayoutRoute route) {
        providers.require(route.getProviderCode());
        return charges.resolve(event.getMerchantServiceId(), event.getAmount());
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
            LogContext.putPayoutId(created.getPayoutId());
            log.info("[Payout][Created] Payout saved, not yet sent. payoutId={}, merchantId={}, "
                    + "originReference={}",
                    created.getPayoutId(), event.getMerchantId(), event.getOriginReference());
            return new PayoutDispatchPlan(created, command.getDestination());
        } catch (DataIntegrityViolationException collision) {
            return recoverConcurrentReplay(event, collision);
        }
    }

    private PayoutDispatchPlan recoverConcurrentReplay(PayoutRequestedEvent event,
            DataIntegrityViolationException collision) {
        PayoutReplay existing = loadReplay(event);
        if (existing == null) throw collision;
        requirePayoutIdMatches(existing, event);
        PayoutDestination destination = prepareReplayDestination(event, buildReplayRoute(existing));
        byte[] fingerprint = PayoutRequestFingerprint.computeFingerprint(event, destination);
        ChargeCalculationResult chargeResult = loadReplayCharges(existing, fingerprint);
        PreparedPayout prepared = buildPreparedReplay(existing, chargeResult);
        LogContext.putPayoutId(prepared.getPayoutId());
        log.info("[Payout][Replay] The same request arrived twice at once; reusing the saved payout, no "
                + "second payout created. payoutId={}", prepared.getPayoutId());
        return new PayoutDispatchPlan(prepared, destination);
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

    private PayoutRoute buildReplayRoute(PayoutReplay replay) {
        return new PayoutRoute(replay.getAccount().getIdentifier(), replay.getAttempt().getProviderCode(),
                replay.getAccount().getAccountType());
    }

    /**
     * Returns the charges already stored for a replayed payout, without re-resolving them. A
     * fingerprint mismatch means the origin reference was reused with different details.
     */
    private ChargeCalculationResult loadReplayCharges(PayoutReplay replay, byte[] fingerprint) {
        Payout payout = replay.getPayout();
        if (!DigestUtils.matches(payout.getRequestSha256(), fingerprint)) {
            throw new IllegalArgumentException("originReference was reused with different payout details");
        }
        return ChargeCalculationResult.builder()
                .customerCharges(payout.getCustomerCharges())
                .merchantCharges(payout.getMerchantCharges())
                .resolvedCharges(List.of())
                .build();
    }

    private PreparedPayout buildPreparedReplay(PayoutReplay replay, ChargeCalculationResult chargeResult) {
        Payout payout = replay.getPayout();
        BigDecimal customerCharges = chargeResult.getCustomerCharges() == null
                ? BigDecimal.ZERO : chargeResult.getCustomerCharges();
        return new PreparedPayout(payout.getId(), replay.getAttempt().getId(),
                replay.getAttempt().getProviderCode(), replay.getAccount().getIdentifier(),
                payout.getAmount().subtract(customerCharges));
    }

}
