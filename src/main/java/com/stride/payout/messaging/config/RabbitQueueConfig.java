package com.stride.payout.messaging.config;

import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Validated RabbitMQ destination tree under app.rabbitmq. Logical exchange and queue keys keep
 * transport configuration outside payout services and event payloads.
 */
@Configuration @Getter @Setter @Validated
@ConfigurationProperties(prefix = "app.rabbitmq")
public class RabbitQueueConfig {
    @NestedConfigurationProperty
    private @Valid Map<String, RabbitExchangeSettings> exchanges = new HashMap<>();
}
