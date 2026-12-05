package com.stride.shared.util;

import lombok.experimental.UtilityClass;
import org.slf4j.MDC;

/**
 * The MDC key that ties one payout's log lines together, printed on every line through
 * {@code logging.pattern.level}, and the scopes that set it.
 *
 * <p>The key is the internal {@code Payout.id}: it is unique per payout, and is the identifier
 * already threaded through almost every existing log line in the dispatch/provider/callback code.
 * Open a scope outside the business transaction so after-commit logs still carry the id.</p>
 */
@UtilityClass
public class LogContext {
    public static final String PAYOUT_ID = "payoutId";

    /** Sets the payout ID until the scope closes, then restores whatever was there before. */
    public Scope withPayoutId(Long payoutId) {
        Scope scope = openPayoutIdScope();
        putPayoutId(payoutId);
        return scope;
    }

    /**
     * Opens a scope in which inner code calls {@link #putPayoutId} once it has resolved the
     * payout; closing restores the previous value.
     */
    public Scope openPayoutIdScope() {
        String previous = MDC.get(PAYOUT_ID);
        return () -> {
            if (previous == null) {
                MDC.remove(PAYOUT_ID);
            } else {
                MDC.put(PAYOUT_ID, previous);
            }
        };
    }

    /** {@code null} clears the key, so a payout without a resolved ID never inherits another's. */
    public void putPayoutId(Long payoutId) {
        if (payoutId == null) {
            MDC.remove(PAYOUT_ID);
        } else {
            MDC.put(PAYOUT_ID, String.valueOf(payoutId));
        }
    }

    /** A scope whose close cannot throw. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
