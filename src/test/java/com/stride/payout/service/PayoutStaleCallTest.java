package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.provider.spi.SettledPayout;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.PayoutRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PayoutStaleCallTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 25, 12, 0);
    private final PayoutAttemptRepository attempts = mock(PayoutAttemptRepository.class);
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutPersistenceService persistence = new PayoutPersistenceService(payouts, attempts,
            mock(PayoutChargeRepository.class),
            Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC), mock(PayoutOutcomePublisher.class));
    private final Payout payout = new Payout();
    private final PayoutAttempt attempt = new PayoutAttempt();

    @Test
    void anAbandonedCallBecomesUnknownAndALateReplyIsStillRecorded() {
        calling(NOW.minusMinutes(11));
        persistence.markStale(7L, NOW.minusMinutes(10));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
        assertThat(attempt.getResponseCode()).isEqualTo("STALE_CALL");

        persistence.record(5L, 7L, new SettledPayout("R1"));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);
    }

    @Test
    void aLateReplyNeverOverridesAQuarantine() {
        calling(NOW.minusMinutes(11));
        persistence.markStale(7L, NOW.minusMinutes(10));
        payout.setResultCode("AMOUNT_MISMATCH");
        persistence.record(5L, 7L, new SettledPayout("R1"));
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
    }

    @Test
    void aRecentCallIsLeftAlone() {
        calling(NOW.minusMinutes(1));
        persistence.markStale(7L, NOW.minusMinutes(10));
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.CALLING);
    }

    private void calling(LocalDateTime startedAt) {
        payout.setId(5L);
        payout.setStatus(PayoutStatus.PENDING);
        attempt.setId(7L);
        attempt.setPayoutId(5L);
        attempt.setState(PayoutAttemptState.CALLING);
        attempt.setStartedAt(startedAt);
        attempt.setNextAttemptAt(startedAt);
        when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
        when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
    }
}
