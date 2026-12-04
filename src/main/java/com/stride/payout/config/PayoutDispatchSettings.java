package com.stride.payout.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Tuning for the dispatch worker under app.payout.dispatch. */
@Configuration
@Getter
@Setter
@ConfigurationProperties(prefix = "app.payout.dispatch")
public class PayoutDispatchSettings {
    private int maxInFlight = 20;
    /** Pause between backup polls for retries and payouts not sent straight away. */
    private Duration pollDelay = Duration.ofSeconds(5);
    /** Pause between sweeps for calls abandoned by a crash. */
    private Duration sweepDelay = Duration.ofSeconds(60);
    /** How long a still-disabled provider is held before PROVIDER_DISABLED is escalated to ops. */
    private Duration retryWindow = Duration.ofMinutes(5);
    /** Age after which an unanswered call is treated as abandoned by a crash. */
    private Duration staleAfter = Duration.ofMinutes(10);
    private Duration shutdownWait = Duration.ofSeconds(150);

    public void setMaxInFlight(int maxInFlight) {
        if (maxInFlight < 1) {
            throw new IllegalArgumentException("app.payout.dispatch.max-in-flight must be at least 1");
        }
        this.maxInFlight = maxInFlight;
    }
}
