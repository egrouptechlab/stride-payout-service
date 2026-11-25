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
    /** Pause between backup runs that look for events due a retry. */
    private Duration pollDelay = Duration.ofSeconds(5);
    /** Wait before the first retry; each later wait doubles, up to an hour. */
    private Duration retryDelay = Duration.ofSeconds(30);
    /** Failed deliveries after which an event is given up on and reported. */
    private int maxAttempts = 10;
}
