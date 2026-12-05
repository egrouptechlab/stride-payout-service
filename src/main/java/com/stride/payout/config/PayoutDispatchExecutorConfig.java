package com.stride.payout.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Creates the dedicated virtual thread executor the dispatch worker sends payouts on. Not a
 * default autowire candidate, so it is never picked up as the executor for {@code @Async} methods
 * elsewhere in the service; {@code PayoutDispatchWorker} asks for it by name.
 */
@Configuration
public class PayoutDispatchExecutorConfig {
    @Bean(destroyMethod = "close", defaultCandidate = false)
    ExecutorService payoutDispatchExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("payout-dispatch-", 0).factory());
    }

    @Bean
    Semaphore payoutDispatchPermits(PayoutDispatchSettings settings) {
        return new Semaphore(settings.getMaxInFlight());
    }
}
