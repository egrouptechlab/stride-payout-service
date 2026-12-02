package com.stride.payout.service.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.messaging.publish.PayoutOutcomePublisher;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PayoutCallbackOutcomeTest {
    private final Payout payout = new Payout();
    private final PayoutAttempt attempt = new PayoutAttempt();

    @Test
    void unknownOutcomeChangesNothing() {
        var callback = apply("{\"outcome\":\"UNKNOWN\",\"amountReported\":false}");
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUBMITTED);
        assertThat(attempt.getState()).isEqualTo(PayoutAttemptState.CALLING);
        assertThat(callback.getDecision()).isEqualTo("IGNORED");
    }

    @Test
    void successWithoutAmountSettlesWhenTheProviderNeverReportsOne() {
        apply("{\"outcome\":\"SUCCESS\",\"amountReported\":false,\"beneficiaryName\":\"JANE DOE\"}");
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.SUCCESS);
        assertThat(payout.getVerifiedName()).isEqualTo("JANE DOE");
    }

    @Test
    void successMissingAnExpectedAmountStaysUnknown() {
        apply("{\"outcome\":\"SUCCESS\",\"amountReported\":true}");
        assertThat(payout.getStatus()).isEqualTo(PayoutStatus.UNKNOWN);
    }

    private ProviderPayoutCallback apply(String summary) {
        var callbacks = mock(ProviderPayoutCallbackRepository.class);
        var attempts = mock(PayoutAttemptRepository.class);
        var payouts = mock(PayoutRepository.class);
        var service = new PayoutCallbackPersistenceService(callbacks, attempts, payouts, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC),
                mock(PayoutOutcomePublisher.class));
        payout.setId(5L);
        payout.setAmount(new BigDecimal("100.00"));
        payout.setStatus(PayoutStatus.SUBMITTED);
        attempt.setId(7L);
        attempt.setPayoutId(5L);
        attempt.setState(PayoutAttemptState.CALLING);
        var callback = new ProviderPayoutCallback();
        callback.setMessageType("RESULT");
        callback.setResultCode("0");
        callback.setProviderTransactionId("IM-FT1");
        callback.setDecision("UNMATCHED");
        callback.setPayload(summary);
        when(attempts.findBySourceAccountIdAndProviderCorrelationId(3L, "C1")).thenReturn(Optional.of(attempt));
        when(attempts.findByIdForUpdate(7L)).thenReturn(Optional.of(attempt));
        when(payouts.findByIdForUpdate(5L)).thenReturn(Optional.of(payout));
        when(callbacks.findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(3L, "C1", "UNMATCHED"))
                .thenReturn(List.of(callback));
        service.applyUnmatched(3L, "C1");
        return callback;
    }
}
