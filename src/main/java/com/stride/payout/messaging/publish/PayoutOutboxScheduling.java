package com.stride.payout.messaging.publish;

import com.stride.payout.config.PayoutOutboxSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** Enables async publishing and runs the timed backup for events not delivered straight away. */
@Configuration
@EnableScheduling
@EnableAsync
@RequiredArgsConstructor
public class PayoutOutboxScheduling implements SchedulingConfigurer {
    private final PayoutOutboxSettings settings;
    private final PayoutMessagePublisher publisher;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(publisher::publishPending, settings.getPollDelay());
    }
}
