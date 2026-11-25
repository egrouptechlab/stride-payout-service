package com.stride.payout.service;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/** The one log line to alert on when a payout needs a person. */
@Slf4j
@UtilityClass
public class ManualIntervention {
    public void report(Long payoutId, String providerCode, String reference, String reason) {
        Guidance guidance = guidance(reason);
        log.error("[Payout][ManualIntervention] {} Next step: {} payoutId={}, providerCode={}, reference={}, reason={}",
                guidance.happened(), guidance.nextStep(), payoutId, providerCode, reference, reason);
    }

    /** A result event ran out of delivery attempts. The payout itself is not changed. */
    public void reportUndelivered(String eventType, String eventId, String businessKey) {
        log.error("[Payout][ManualIntervention] A result event could not be delivered and will not be retried; "
                        + "consumers have not been told. The payout status is unaffected. Next step: fix the broker "
                        + "or destination, then reset the outbox row to resend. eventType={}, eventId={}, "
                        + "businessKey={}, reason=EVENT_UNDELIVERED",
                eventType, eventId, businessKey);
    }

    private Guidance guidance(String reason) {
        return switch (reason) {
            case "NOT_SENT" -> new Guidance(
                    "Payout FAILED because retries ran out; nothing reached the provider.",
                    "fix the cause shown in the earlier [Payout][Held] or [Payout][Retryable] lines, confirm Finance "
                            + "released any hold, then ask for a new payout with a new reference.");
            case "FINANCE_TIMEOUT" -> new Guidance(
                    "Payout is held as PENDING and was not sent: Finance did not answer, so a hold may or may not exist.",
                    "check the hold in Finance and resolve through operations; this alert is raised only once.");
            case "OUTCOME_UNKNOWN" -> new Guidance(
                    "The provider gave no clear answer, so money may have moved.",
                    "confirm with the provider using the reference before doing anything; do not resend.");
            case "STALE_CALL" -> new Guidance(
                    "A provider call was never recorded, probably a crash or restart, so money may have moved.",
                    "confirm with the provider before doing anything; do not resend.");
            case "AMOUNT_MISMATCH" -> new Guidance(
                    "The provider reported success for a different amount than we sent; payout is UNKNOWN.",
                    "reconcile with the provider statement; later callbacks will not resolve it.");
            case "PROVIDER_DISABLED" -> new Guidance(
                    "Payout is waiting because its provider is switched off.",
                    "switch the provider on, or confirm that the wait is intended.");
            case "LEGACY_UNSENT" -> new Guidance(
                    "An old API payout was never sent and will never be sent automatically.",
                    "decide with operations whether it should still be paid.");
            default -> new Guidance("Payout needs attention.", "check the payout and the provider before acting.");
        };
    }

    private record Guidance(String happened, String nextStep) {}
}
