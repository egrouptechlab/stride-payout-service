package com.stride.payout.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import java.time.Duration;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Merchant webhook delivery policy; disabled until live verification is complete.
 * There is no vault integration in this codebase, so delivery does not sign requests.
 */
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "app.webhook-sender")
public class WebhookSenderConfig {
    private boolean enabled;
    private Duration fixedDelay = Duration.ofSeconds(1);
    private Duration timeout = Duration.ofSeconds(10);
    /** Added on top of {@code timeout} when claiming, so a slow delivery's own row isn't re-claimed. */
    private Duration claimMargin = Duration.ofSeconds(5);
    @NotEmpty
    private List<Duration> retrySchedule = List.of(Duration.ofSeconds(3), Duration.ofSeconds(60), Duration.ofSeconds(300));
    @Min(1)
    private int maxAttempts = 6;
    @Min(1)
    @Max(100)
    private int batchSize = 20;
}
