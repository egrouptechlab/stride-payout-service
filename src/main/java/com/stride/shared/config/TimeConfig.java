package com.stride.shared.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TimeConfig {
    /**
     * The service's one time zone: the Clock bean and the JVM default zone (set in
     * PayoutServiceApplication) must both be this, or LocalDateTime values from the clock are shifted
     * by the difference on their way to the database. Stored values stay UTC either way, because
     * hibernate.jdbc.time_zone=UTC converts on write and read; API LocalDateTime fields are this zone.
     */
    public static final ZoneId ZONE = ZoneId.of("Africa/Nairobi");

    @Bean
    public Clock clock() {
        return Clock.system(ZONE);
    }
}
