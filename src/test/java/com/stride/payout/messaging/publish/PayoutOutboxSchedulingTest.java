package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.stride.payout.config.PayoutOutboxSettings;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

class PayoutOutboxSchedulingTest {
    @Test
    void publishesPendingEventsAtTheConfiguredInterval() {
        var settings = new PayoutOutboxSettings();
        assertThat(settings.getPollDelay()).isEqualTo(Duration.ofSeconds(1));
        settings.setPollDelay(Duration.ofSeconds(5));
        var publisher = mock(PayoutMessagePublisher.class);
        var registrar = new ScheduledTaskRegistrar();

        new PayoutOutboxScheduling(settings, publisher).configureTasks(registrar);

        var tasks = registrar.getFixedDelayTaskList();
        assertThat(tasks).extracting(IntervalTask::getIntervalDuration).containsExactly(Duration.ofSeconds(5));
        tasks.getFirst().getRunnable().run();
        verify(publisher).publishPending();
    }
}
