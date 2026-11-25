package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.finance.FinanceHoldUncertainException;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PayoutDeferralServiceTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 25, 12, 0);
    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutOutcomePublisher outcomes = mock(PayoutOutcomePublisher.class);
    private final Payout payout = new Payout();
    private final PayoutAttempt attempt = new PayoutAttempt();

    @Test
    void firstFailureIsRetriedWithBackoff() {
        defer(new IllegalStateException("finance down"));
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.PREPARED);
        assertThat(attempt.getFirstFailedAt()).isEqualTo(NOW);
        assertThat(attempt.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PENDING);
    }

    @Test
    void failsOnceTheRetryWindowHasPassed() {
        attempt.setFirstFailedAt(NOW.minusMinutes(5));
        attempt.setTryCount(7);
        defer(new IllegalStateException("finance down"));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.FAILED);
        assertThat(payout.getResultCode()).isEqualTo("NOT_SENT");
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.REJECTED);
        verify(outcomes).publishFinalResult(payout);
    }

    @Test
    void aFinanceTimeoutAtTheEndStopsRetryingWithoutFailing() {
        attempt.setFirstFailedAt(NOW.minusMinutes(5));
        defer(new FinanceHoldUncertainException(new RuntimeException()));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PENDING);
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.PREPARED);
        assertThat(attempt.getNextAttemptAt()).isNull();
        verify(outcomes, never()).publishFinalResult(payout);
    }

    @Test
    void aDisabledProviderNeverFailsThePayout() {
        attempt.setFirstFailedAt(NOW.minusHours(1));
        defer(new ProviderDisabledException("IM_KE"));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PENDING);
        assertThat(attempt.getFirstFailedAt()).isNull();
        assertThat(attempt.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void doesNothingToAnAttemptThatIsNoLongerCalling() {
        attempt.setState(PayoutAttemptState.UNKNOWN);
        defer(new IllegalStateException());
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.UNKNOWN);
        assertThat(attempt.getNextAttemptAt()).isNull();
    }

    private void defer(RuntimeException cause) {
        payout.setId(5L);
        payout.setStatus(PayoutStatus.PENDING);
        attempt.setId(7L);
        attempt.setPayoutId(5L);
        if (attempt.getState() == null) attempt.setState(PayoutAttemptState.CALLING);
        when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
        when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
        new PayoutDeferralService(attempts, payouts, outcomes,
                Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC), new PayoutDispatchSettings())
                .defer(7L, cause);
    }
}
