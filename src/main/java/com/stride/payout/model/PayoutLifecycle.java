package com.stride.payout.model;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.provider.spi.PayoutAttemptState;
import java.util.Objects;

/** Applies paired payout and attempt states while rejecting invalid lifecycle transitions. */
public final class PayoutLifecycle {
    private PayoutLifecycle() {}

    public static void initialize(Payout payout) {
        updateStatus(payout, PayoutStatus.PENDING);
    }

    public static void transition(Payout payout, PayoutAttempt attempt, PayoutAttemptState target) {
        if (!Objects.equals(payout.getId(), attempt.getPayoutId())) {
            throw new IllegalStateException("attempt does not belong to payout");
        }
        PayoutAttemptState current = attempt.getState();
        if (!isAllowed(current, target)
                || payout.getStatus() == PayoutStatus.SUCCESS || payout.getStatus() == PayoutStatus.FAILED
                || "AMOUNT_MISMATCH".equals(payout.getResultCode())) {
            throw new IllegalStateException("invalid payout lifecycle transition: " + current + " -> " + target);
        }
        PayoutStatus status = switch (target) {
            case ACCEPTED -> PayoutStatus.SUBMITTED;
            case UNKNOWN -> PayoutStatus.UNKNOWN;
            case SETTLED -> PayoutStatus.SUCCESS;
            case REJECTED -> PayoutStatus.FAILED;
            default -> throw new IllegalArgumentException("not a payout outcome state: " + target);
        };
        attempt.setState(target);
        updateStatus(payout, status);
    }

    private static boolean isAllowed(PayoutAttemptState current, PayoutAttemptState target) {
        if (current == null || target == null) return false;
        return switch (current) {
            case PREPARED -> target == PayoutAttemptState.REJECTED;
            case CALLING -> target == PayoutAttemptState.ACCEPTED || target == PayoutAttemptState.UNKNOWN
                    || target == PayoutAttemptState.SETTLED || target == PayoutAttemptState.REJECTED;
            case ACCEPTED -> target == PayoutAttemptState.UNKNOWN || target == PayoutAttemptState.SETTLED
                    || target == PayoutAttemptState.REJECTED;
            case UNKNOWN -> target == PayoutAttemptState.UNKNOWN || target == PayoutAttemptState.ACCEPTED
                    || target == PayoutAttemptState.SETTLED || target == PayoutAttemptState.REJECTED;
            case REJECTED, SETTLED -> false;
        };
    }

    private static void updateStatus(Payout payout, PayoutStatus status) {
        payout.setStatus(status);
        payout.setStatusDescription(status.description());
    }
}
