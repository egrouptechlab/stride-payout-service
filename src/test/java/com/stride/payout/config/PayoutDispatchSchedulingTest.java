package com.stride.payout.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.stride.payout.service.PayoutDispatchWorker;
import com.stride.payout.service.PayoutRecoveryService;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

class PayoutDispatchSchedulingTest {
    @Test
    void runsPollingSweepAndReminderAtTheConfiguredIntervals() {
        var settings = new PayoutDispatchSettings();
        settings.setPollDelay(Duration.ofMillis(250));
        settings.setSweepDelay(Duration.ofSeconds(30));
        settings.setReminderDelay(Duration.ofMinutes(15));
        var worker = mock(PayoutDispatchWorker.class);
        var recovery = mock(PayoutRecoveryService.class);
        var registrar = new ScheduledTaskRegistrar();

        new PayoutDispatchScheduling(settings, worker, recovery).configureTasks(registrar);

        var tasks = registrar.getFixedDelayTaskList();
        assertThat(tasks).extracting(IntervalTask::getIntervalDuration)
                .containsExactly(Duration.ofMillis(250), Duration.ofSeconds(30), Duration.ofMinutes(15));
        tasks.forEach(task -> task.getRunnable().run());
        verify(worker).poll();
        verify(recovery).sweepStaleCalls();
        verify(recovery).remindHeldOnFinanceTimeout();
    }
}
