package com.stride.payout.service.callback;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.server.ResponseStatusException;

class PayoutCallbackServiceTest {
    private final PayoutCallbackPersistenceService persistence = mock(PayoutCallbackPersistenceService.class);

    private final PayoutCallbackService service = new PayoutCallbackService(persistence);

    private final ProviderCallbackResult result = ProviderCallbackResult.builder()
            .providerCorrelationId("C1").outcome(ProviderCallbackOutcome.SUCCESS)
            .providerTransactionId("R1").resultCode("0").build();

    @Nested
    @DisplayName("A duplicate callback still retries matching, and an unrelated integrity failure is not acknowledged")
    class Receive {
        @Test
        void duplicateCallbackStillRetriesMatching() {
            doThrow(new DataIntegrityViolationException("duplicate"))
                    .when(persistence).persist(1L, "RESULT", "body", result);
            when(persistence.isDuplicate(1L, "RESULT", "body")).thenReturn(true);
            service.receive(42L, 1L, "body", result);
            verify(persistence).applyUnmatched(42L, 1L, "C1");
        }

        @Test
        void unrelatedDatabaseIntegrityFailureIsNotAcknowledged() {
            doThrow(new DataIntegrityViolationException("other"))
                    .when(persistence).persist(1L, "RESULT", "body", result);
            assertThatThrownBy(() -> service.receive(42L, 1L, "body", result))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Nested
    @DisplayName("A callback without an account is matched by correlation ID, and an unmatched one is refused so the provider retries")
    class ByCorrelation {
        @Test
        void receiveByCorrelationResolvesAccountFromTheMatchingAttempt() {
            when(persistence.resolveSourceAccountId("C1")).thenReturn(Optional.of(1L));
            service.receiveByCorrelation(42L, "body", result);
            verify(persistence).persist(1L, "RESULT", "body", result);
            verify(persistence).applyUnmatched(42L, 1L, "C1");
        }

        @Test
        void receiveByCorrelationRejectsAnUnmatchedCorrelationIdForRetry() {
            when(persistence.resolveSourceAccountId("C1")).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.receiveByCorrelation(42L, "body", result))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("404");
        }
    }
}
