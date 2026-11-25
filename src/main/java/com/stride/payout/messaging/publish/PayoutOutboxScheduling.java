package com.stride.payout.messaging.publish;

import com.stride.payout.config.PayoutOutboxSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** Enables scheduling and publishes pending outbox events at the configured interval. */
@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class PayoutOutboxScheduling implements SchedulingConfigurer {
    private final PayoutOutboxSettings settings;
    private final PayoutMessagePublisher publisher;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(publisher::publishPending, settings.getPollDelay());
    }
}
