package com.stride.payout.config;

import com.stride.payout.service.PayoutDispatchWorker;
import com.stride.payout.service.PayoutRecoveryService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** Schedules the dispatch worker, and the stale-call sweep from the settings. */
@Configuration
@RequiredArgsConstructor
public class PayoutDispatchScheduling implements SchedulingConfigurer {
    private final PayoutDispatchSettings settings;
    private final PayoutDispatchWorker worker;
    private final PayoutRecoveryService recovery;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(worker::dispatchDueAttempts, settings.getPollDelay());
        registrar.addFixedDelayTask(recovery::sweepStaleCalls, settings.getSweepDelay());
    }
}
