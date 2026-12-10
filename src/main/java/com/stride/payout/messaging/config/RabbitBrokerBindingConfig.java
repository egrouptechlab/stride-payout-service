package com.stride.payout.messaging.config;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.stereotype.Component;

/**
 * Declares the exchanges and queue bindings configured under {@code app.rabbitmq}. Each queue
 * receives its own dead-letter destination, keeping failed payout and result messages attributable
 * to their source flow. Identity merchant updates use REST and are not declared as a queue.
 * The configured routing keys also drive outbound publishing.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RabbitBrokerBindingConfig {

    private static final String DEAD_LETTER_EXCHANGE_ARG = "x-dead-letter-exchange";
    private static final String DEAD_LETTER_ROUTING_KEY_ARG = "x-dead-letter-routing-key";

    private final AmqpAdmin rabbitAdmin;
    private final RabbitQueueConfig queueConfig;

    @PostConstruct
    void createQueuesOnStartup() {
        for (Map.Entry<String, RabbitExchangeSettings> exchangeEntry : queueConfig.getExchanges().entrySet()) {
            String exchangeKey = exchangeEntry.getKey();
            RabbitExchangeSettings exchangeConfig = exchangeEntry.getValue();
            List<Map.Entry<String, RabbitQueueSettings>> queues = exchangeConfig.getQueues().entrySet().stream()
                    .filter(queueEntry -> !isRetiredIdentityMerchantQueue(exchangeKey, queueEntry.getKey()))
                    .toList();
            if (queues.isEmpty()) continue;

            DirectExchange exchange = new DirectExchange(exchangeConfig.getName());
            rabbitAdmin.declareExchange(exchange);

            for (Map.Entry<String, RabbitQueueSettings> queueEntry : queues) {
                createDeadLetterQueue(queueEntry.getValue());
                createMainQueueBoundToExchange(exchange, queueEntry.getValue());
            }
        }
    }

    private boolean isRetiredIdentityMerchantQueue(String exchangeKey, String queueKey) {
        return "identity".equals(exchangeKey) && "merchant-features".equals(queueKey);
    }

    /**
     * Declares a durable dead-letter queue and binds it to the configured dead-letter exchange.
     * Exhausted listener deliveries remain available for flow-specific investigation.
     */
    private void createDeadLetterQueue(RabbitQueueSettings queueConfig) {
        DirectExchange deadLetterExchange = new DirectExchange(queueConfig.getDeadLetterExchange());
        rabbitAdmin.declareExchange(deadLetterExchange);

        Queue deadLetterQueue = new Queue(queueConfig.getDeadLetterQueue(), true);
        rabbitAdmin.declareQueue(deadLetterQueue);

        rabbitAdmin.declareBinding(BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(queueConfig.getDeadLetterRoutingKey()));
    }

    /**
     * Declares the durable consumer queue with broker dead-letter arguments, then binds its
     * routing key to the source exchange used by the producer.
     */
    private void createMainQueueBoundToExchange(DirectExchange exchange, RabbitQueueSettings queueConfig) {
        Map<String, Object> deadLetterArgs = Map.of(
                DEAD_LETTER_EXCHANGE_ARG, queueConfig.getDeadLetterExchange(),
                DEAD_LETTER_ROUTING_KEY_ARG, queueConfig.getDeadLetterRoutingKey());
        Queue queue = new Queue(queueConfig.getName(), true, false, false, deadLetterArgs);
        rabbitAdmin.declareQueue(queue);

        rabbitAdmin.declareBinding(BindingBuilder.bind(queue).to(exchange).with(queueConfig.getRoutingKey()));

        log.info("[RabbitMQ] created queue={}, exchange={}, routingKey={}, deadLetterQueue={}",
                queueConfig.getName(), exchange.getName(), queueConfig.getRoutingKey(), queueConfig.getDeadLetterQueue());
    }
}
