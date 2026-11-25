package com.stride.payout.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.stride.payout.config.PayoutDispatchSettings;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.payout.repository.PayoutAttemptRepository;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;

class PayoutRecoveryServiceTest {
    @Test
    void remindsAboutEveryPayoutStillHeldAfterAFinanceTimeout() {
        var attempts = mock(PayoutAttemptRepository.class);
        var first = held(5L);
        var second = held(6L);
        when(attempts.findHeldOnFinanceTimeout(any())).thenReturn(List.of(first, second));
        var recovery = new PayoutRecoveryService(attempts, mock(PayoutPersistenceService.class),
                Clock.systemUTC(), new PayoutDispatchSettings());

        try (var intervention = mockStatic(ManualIntervention.class)) {
            recovery.remindHeldOnFinanceTimeout();
            intervention.verify(() -> ManualIntervention.report(5L, "IM_KE", "900000000005", "FINANCE_TIMEOUT"));
            intervention.verify(() -> ManualIntervention.report(6L, "IM_KE", "900000000006", "FINANCE_TIMEOUT"));
        }
    }

    private PayoutAttempt held(Long payoutId) {
        var attempt = new PayoutAttempt();
        attempt.setPayoutId(payoutId);
        attempt.setProviderCode("IM_KE");
        attempt.setProviderCorrelationId("90000000000" + payoutId);
        attempt.setState(PayoutAttemptState.PREPARED);
        return attempt;
    }
}
