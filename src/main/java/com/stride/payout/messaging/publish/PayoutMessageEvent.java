package com.stride.payout.messaging.publish;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * In-memory event raised while a payout transaction changes to a terminal state. It carries a
 * consumer-specific payload but does not itself send to RabbitMQ. {@link PayoutMessagePublisher}
 * sends it after that transaction commits.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class PayoutMessageEvent {
    private String eventType;
    private String businessKey;
    private Object payload;

    public PayoutMessageEvent(String eventType, Object payload) {
        this.eventType = eventType;
        this.payload = payload;
    }
}
