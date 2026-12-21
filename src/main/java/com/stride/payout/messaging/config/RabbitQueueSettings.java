package com.stride.payout.messaging.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * Consumer queue route, accepted event types, and dead-letter destination. Binding configuration
 * declares these values on the broker; publishers use the routing key to address the queue.
 */
@Getter
@Setter
public class RabbitQueueSettings {
    @NotBlank
    private String name;
    @NotBlank
    private String routingKey;
    @NotEmpty
    private List<String> eventTypes = List.of();
    @NotBlank
    private String deadLetterExchange;
    @NotBlank
    private String deadLetterQueue;
    @NotBlank
    private String deadLetterRoutingKey;
}
