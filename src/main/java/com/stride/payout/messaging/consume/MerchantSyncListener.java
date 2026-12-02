package com.stride.payout.messaging.consume;

import com.stride.payout.service.MerchantSyncService;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Consumes merchant updates from identity. The queue contract is COLLECTION-only;
 * feature filtering is the producer's responsibility.
 */
@Component
@RequiredArgsConstructor
public class MerchantSyncListener {

    private final MerchantSyncService merchantSyncService;

    /**
     * Applies an identity merchant snapshot. Processing failures propagate to the configured
     * bounded retry/dead-letter policy rather than acknowledging an unapplied update.
     */
    @RabbitListener(
            queues = "#{@rabbitQueueConfig.exchanges['identity'].queues['merchant-features'].name}",
            containerFactory = "payoutRabbitListenerContainerFactory")
    public void onMerchantFeatureChanged(MerchantFeatureChangedEvent event) {
        merchantSyncService.sync(event);
    }
}
