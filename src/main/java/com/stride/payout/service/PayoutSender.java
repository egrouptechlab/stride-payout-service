package com.stride.payout.service;

import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.ProviderValidationException;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.payout.service.callback.PayoutCallbackPersistenceService;
import com.stride.shared.util.FailureSummary;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Sends one claimed attempt: saves the provider reference, submits and records the outcome. Finance
 * learns the result from the terminal result event, as it does for Collection's receipts. It never releases a claim itself; {@link PayoutNotSentException} tells the caller that
 * nothing was sent. Provider HTTP runs outside persistence transactions.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutSender {
    private final PayoutPersistenceService persistence;
    private final PayoutCallbackPersistenceService callbacks;

    public void send(PayoutProvider provider, PreparedPayout prepared, PayoutProviderRequest command,
                     Long accountId) {
        Optional<String> reference = prepareProviderSubmission(provider, prepared, command);
        log.info("[Payout][Dispatch] Sending to provider. payoutId={}, providerCode={}, "
                + "destinationType={}, reference={}",
                prepared.getPayoutId(), prepared.getProviderCode(), command.getDestinationType(),
                reference.orElse("pending"));
        ProviderDispatchResult outcome = submit(provider, command);
        persistence.record(prepared.getPayoutId(), prepared.getAttemptId(), outcome);
        reference.or(() -> acceptedReference(outcome))
                .ifPresent(known -> callbacks.applyUnmatched(null, accountId, known));
    }

    /** Everything before provider contact: any failure here leaves the payout unsent. */
    private Optional<String> prepareProviderSubmission(PayoutProvider provider, PreparedPayout prepared,
                                     PayoutProviderRequest command) {
        try {
            if (provider.sendingDisabled(command.getType())) {
                log.warn("[Payout][ProviderDisabled] Not sent because the provider is switched off; the payout stays "
                        + "unsent until it is enabled. payoutId={}, providerCode={}",
                        prepared.getPayoutId(), provider.providerCode());
                throw new ProviderDisabledException(provider.providerCode());
            }
            Optional<String> reference =
                    provider.generateReference(prepared.getPayoutId(), prepared.getSourceIdentifier());
            reference.ifPresent(value ->
                    persistence.assignReference(prepared.getPayoutId(), prepared.getAttemptId(), value));
            return reference;
        } catch (RuntimeException unsent) {
            log.warn("[Payout][Held] Not sent: preparing the payment failed before the provider was contacted. "
                    + "No money moved. payoutId={}, attemptId={}, providerCode={}, failure={}",
                    prepared.getPayoutId(), prepared.getAttemptId(), prepared.getProviderCode(),
                    FailureSummary.of(unsent));
            throw new PayoutNotSentException(unsent);
        }
    }

    /** Only a proven pre-dispatch failure is unsent; a transport error may have moved funds. */
    private ProviderDispatchResult submit(PayoutProvider provider, PayoutProviderRequest command) {
        try {
            return provider.dispatch(command);
        } catch (PreDispatchException | ProviderDisabledException unsent) {
            log.warn("[Payout][Retryable] Payment request never left for the provider (for example sign-in or "
                    + "setup failed, or the provider was switched off). No money moved; it can be tried again. "
                    + "payoutId={}, failure={}",
                    command.getPayoutId(), FailureSummary.of(unsent));
            throw new PayoutNotSentException(unsent);
        } catch (ProviderValidationException invalid) {
            log.warn("[Payout][Rejected] Payout FAILED with LOCAL_VALIDATION: the provider adapter refused it "
                    + "before sending. Check the account setup for this provider. payoutId={}, reason={}",
                    command.getPayoutId(), invalid.getMessage());
            return new RejectedPayout("LOCAL_VALIDATION", "Invalid payout request or configuration");
        } catch (RuntimeException unknown) {
            log.error("[Payout][Unknown] The provider call failed unexpectedly, so money may have moved. The "
                    + "payout will be marked UNKNOWN and not resent. payoutId={}, failure={}",
                    command.getPayoutId(), FailureSummary.of(unknown));
            return new UncertainPayout("provider call outcome unavailable");
        }
    }

    private Optional<String> acceptedReference(ProviderDispatchResult outcome) {
        return outcome instanceof AcceptedPayout accepted
                ? Optional.of(accepted.getProviderCorrelationId())
                : Optional.empty();
    }
}
