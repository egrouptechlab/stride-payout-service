package com.stride.payout.service.webhook;

import com.stride.payout.config.WebhookSenderConfig;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MerchantWebhookSenderServiceTest {
    final MerchantWebhookSenderPersistenceService persistence = mock(MerchantWebhookSenderPersistenceService.class);

    final MerchantWebhookDeliveryAdapter adapter = mock(MerchantWebhookDeliveryAdapter.class);

    final WebhookSenderConfig config = new WebhookSenderConfig();

    final MerchantWebhookSenderService service = new MerchantWebhookSenderService(persistence, adapter, config);

    @Nested
    @DisplayName("Sending is off by default, each run handles a bounded batch, and an empty claim ends the batch without calling the adapter")
    class Scheduling {
        @Test
        void disabledByDefaultMakesNoCalls() {
            service.send();

            verifyNoInteractions(persistence, adapter);
        }

        @Test
        void boundedBatchPreventsUnboundedSchedulerWork() {
            config.setEnabled(true);
            config.setBatchSize(2);
            var claim = ClaimedWebhook.builder().webhookId(1L).build();
            when(persistence.claimNext()).thenReturn(Optional.of(claim));
            when(adapter.deliver(claim)).thenReturn(WebhookDeliveryResult.builder().httpStatus((short) 200).build());

            service.send();

            verify(adapter, times(2)).deliver(claim);
            verify(persistence, times(2)).recordAttempt(eq(claim), any());
        }

        @Test
        void emptyClaimStopsTheBatchWithoutCallingTheAdapter() {
            config.setEnabled(true);
            when(persistence.claimNext()).thenReturn(Optional.empty());

            service.send();

            verifyNoInteractions(adapter);
        }
    }

    @Nested
    @DisplayName("Each webhook is claimed before it is delivered")
    class Delivery {
        @Test
        void claimsBeforeDelivering() {
            config.setEnabled(true);
            var claim = ClaimedWebhook.builder().webhookId(1L).build();
            var result = WebhookDeliveryResult.builder().httpStatus((short) 200).build();
            when(persistence.claimNext()).thenReturn(Optional.of(claim), Optional.empty());
            when(adapter.deliver(claim)).thenReturn(result);

            service.send();

            var order = org.mockito.Mockito.inOrder(persistence, adapter);
            order.verify(persistence).claimNext();
            order.verify(adapter).deliver(claim);
            order.verify(persistence).recordAttempt(claim, result);
        }
    }
}
