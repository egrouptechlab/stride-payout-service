package com.stride.payout.messaging.queues;

import com.stride.payout.messaging.config.RabbitQueueConfig;
import com.stride.payout.messaging.config.RabbitExchangeSettings;
import com.stride.payout.messaging.config.RabbitQueueSettings;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Resolves an outbound event type to the exchange and routing key configured in
 * {@link RabbitQueueConfig}. Finance and Notification results use separate destinations; the
 * publisher reports a missing route rather than guessing where an event should go.
 */
@Component
@RequiredArgsConstructor
public class EventQueueFinder {

    private final RabbitQueueConfig queueConfig;

    /**
     * Selects the first configured destination listing the exact event type.
     *
     * @return its exchange and routing key, or empty when no queue declares the event type
     */
    public Optional<RabbitDestination> findQueueFor(String eventType) {
        for (RabbitExchangeSettings exchangeConfig : queueConfig.getExchanges().values()) {
            for (RabbitQueueSettings queueConfig : exchangeConfig.getQueues().values()) {
                if (queueConfig.getEventTypes().contains(eventType)) {
                    return Optional.of(RabbitDestination.builder()
                            .exchange(exchangeConfig.getName())
                            .routingKey(queueConfig.getRoutingKey())
                            .build());
                }
            }
        }
        return Optional.empty();
    }
}
