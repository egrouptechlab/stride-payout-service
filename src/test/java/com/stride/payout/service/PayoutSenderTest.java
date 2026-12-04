package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderValidationException;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.payout.service.callback.PayoutCallbackPersistenceService;
import java.math.BigDecimal;
import java.util.Optional;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Sending a claimed attempt whose funds Finance already holds. */
class PayoutSenderTest {
    private final PayoutPersistenceService persistence = mock(PayoutPersistenceService.class);

    private final PayoutCallbackPersistenceService callbacks = mock(PayoutCallbackPersistenceService.class);

    private final PayoutProvider provider = mock(PayoutProvider.class);

    private final PayoutSender sender = new PayoutSender(persistence, callbacks);

    private final PreparedPayout prepared = new PreparedPayout(5L, 7L, "SAF_KE", "600000", new BigDecimal("95.00"));

    private final PayoutProviderRequest request = new PayoutProviderRequest();

    @Nested
    @DisplayName("An accepted reply is recorded and matched to early callbacks; our own reference is saved before sending and callbacks apply after an uncertain outcome")
    class Sending {
        @Test
        void anAcceptedResponseIsRecordedAndMatchedToEarlyCallbacks() {
            when(provider.dispatch(request)).thenReturn(new AcceptedPayout("C1"));
            sender.send(provider, prepared, request, 3L);
            verify(persistence).record(5L, 7L, new AcceptedPayout("C1"));
            verify(callbacks).applyUnmatched(3L, "C1");
        }

        @Test
        void anOwnReferenceIsSavedBeforeSendingAndCallbacksApplyAfterAnUncertainOutcome() {
            when(provider.reference(5L, "600000")).thenReturn(Optional.of("900000000005"));
            when(provider.dispatch(request)).thenReturn(new UncertainPayout("timeout"));
            sender.send(provider, prepared, request, 3L);
            var order = inOrder(persistence, provider, callbacks);
            order.verify(persistence).assignReference(5L, 7L, "900000000005");
            order.verify(provider).dispatch(request);
            order.verify(callbacks).applyUnmatched(3L, "900000000005");
        }
    }

    @Nested
    @DisplayName("A disabled provider or a failure before the request leaves is reported as not sent; a failure after the provider call never is")
    class NotSent {
        @Test
        void aDisabledProviderIsReportedAsNotSentAndNothingIsSent() {
            when(provider.sendingDisabled()).thenReturn(true);
            assertThatThrownBy(() -> sender.send(provider, prepared, request, 3L)).isInstanceOf(PayoutNotSentException.class);
            verify(persistence, never()).assignReference(any(), any(), any());
            verify(provider, never()).dispatch(any());
        }

        @Test
        void aFailureBeforeTheRequestLeavesIsReportedAsNotSent() {
            when(provider.dispatch(request)).thenThrow(new PreDispatchException(new RuntimeException()));
            assertThatThrownBy(() -> sender.send(provider, prepared, request, 3L)).isInstanceOf(PayoutNotSentException.class);
            verify(persistence, never()).record(any(), any(), any());
        }

        @Test
        void aFailureAfterTheProviderCallIsNeverReportedAsNotSent() {
            when(provider.dispatch(request)).thenReturn(new AcceptedPayout("C1"));
            doThrow(new IllegalStateException("db down")).when(persistence).record(any(), any(), any());
            Assertions.assertThatThrownBy(() -> sender.send(provider, prepared, request, 3L))
                    .isInstanceOf(IllegalStateException.class).isNotInstanceOf(PayoutNotSentException.class);
        }

        @Test
        void anIllegalArgumentFromDispatchIsUncertain() {
            when(provider.dispatch(request)).thenThrow(new IllegalArgumentException("bad response"));

            sender.send(provider, prepared, request, 3L);

            verify(persistence).record(5L, 7L, new UncertainPayout("provider call outcome unavailable"));
        }

        @Test
        void explicitPreSubmissionValidationFailureIsRejected() {
            when(provider.dispatch(request)).thenThrow(
                    new ProviderValidationException(new IllegalArgumentException("invalid")));

            sender.send(provider, prepared, request, 3L);

            verify(persistence).record(5L, 7L,
                    new RejectedPayout("LOCAL_VALIDATION", "Invalid payout request or configuration"));
        }
    }
}
