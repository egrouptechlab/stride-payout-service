package com.stride.shared.config;

import java.time.Clock;
import java.time.ZoneId;
import java.util.TimeZone;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TimeConfig {
    /**
     * The service's one time zone: the Clock bean and the JVM default zone must both be this, or
     * LocalDateTime values from the clock are shifted by the difference on their way to the database.
     * Stored values stay UTC either way, because hibernate.jdbc.time_zone=UTC converts on write and
     * read; API LocalDateTime fields are this zone.
     */
    public static final ZoneId ZONE = ZoneId.of("Africa/Nairobi");

    /**
     * Sets the JVM default zone to {@link #ZONE}. Hibernate binds every LocalDateTime against the JVM
     * default, as do its own @CreationTimestamp/@UpdateTimestamp generators, and the host's zone can't be
     * relied on (the container image is UTC). A static BeanFactoryPostProcessor runs before any
     * singleton is created, so this happens before the EntityManagerFactory or any repository exists.
     */
    @Bean
    public static BeanFactoryPostProcessor defaultTimeZone() {
        return beanFactory -> TimeZone.setDefault(TimeZone.getTimeZone(ZONE));
    }

    @Bean
    public Clock clock() {
        return Clock.system(ZONE);
    }
}
