package com.stride.payout.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Tuning for the result event outbox under app.outbox. */
@Configuration
@Getter
@Setter
@ConfigurationProperties(prefix = "app.outbox")
public class PayoutOutboxSettings {
    /** Pause between attempts to publish pending events. */
    private Duration pollDelay = Duration.ofSeconds(1);
}
