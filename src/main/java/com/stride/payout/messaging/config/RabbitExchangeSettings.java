package com.stride.payout.messaging.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.HashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/**
 * Exchange name and logical queue definitions loaded from app.rabbitmq. Queue keys are used by
 * listeners and publishers to find configured routes without embedding environment names.
 */
@Getter
@Setter
public class RabbitExchangeSettings {
    @NotBlank
    private String name;
    @NotEmpty
    private Map<String, RabbitQueueSettings> queues = new HashMap<>();
}
