package com.stride.payout.messaging.queues;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Resolved exchange and routing key for one outbound event. The publisher receives this pair from
 * queue configuration rather than deriving broker names from an event type.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class RabbitDestination {
    private String exchange;
    private String routingKey;
}
