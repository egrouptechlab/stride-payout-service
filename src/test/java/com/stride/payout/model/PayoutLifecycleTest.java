package com.stride.payout.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.provider.spi.PayoutAttemptState;
import org.junit.jupiter.api.Test;

class PayoutLifecycleTest {
    private final Payout payout = new Payout();
    private final PayoutAttempt attempt = new PayoutAttempt();

    PayoutLifecycleTest() {
        payout.setId(5L);
        payout.setStatus(PayoutStatus.PENDING);
        attempt.setPayoutId(5L);
        attempt.setState(PayoutAttemptState.CALLING);
    }

    @Test
    void recordsPairedOutcomeAndStatusDescription() {
        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.ACCEPTED);
        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.SETTLED);

        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);
        assertThat(payout.getStatusDescription()).isEqualTo(PayoutStatus.SUCCESS.description());
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.SETTLED);
    }

    @Test
    void rejectsTerminalAndQuarantinedTransitionsWithoutChangingState() {
        PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.SETTLED);
        assertThatThrownBy(() -> PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.REJECTED))
                .isInstanceOf(IllegalStateException.class);
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);

        payout.setStatus(PayoutStatus.UNKNOWN);
        payout.setResultCode("AMOUNT_MISMATCH");
        attempt.setState(PayoutAttemptState.UNKNOWN);
        assertThatThrownBy(() -> PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.SETTLED))
                .isInstanceOf(IllegalStateException.class);
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.UNKNOWN);
    }

    @Test
    void rejectsAnAttemptBelongingToAnotherPayout() {
        attempt.setPayoutId(6L);
        assertThatThrownBy(() -> PayoutLifecycle.transition(payout, attempt, PayoutAttemptState.SETTLED))
                .isInstanceOf(IllegalStateException.class);
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PENDING);
    }
}
