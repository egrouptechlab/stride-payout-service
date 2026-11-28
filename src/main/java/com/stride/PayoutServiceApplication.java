package com.stride;

import com.stride.shared.config.TimeConfig;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Starts the payout service and discovers components in the payout, platform, and shared packages.
 * Keeping the application class at this package root includes all three areas in component scanning.
 */
@SpringBootApplication
public class PayoutServiceApplication {
    static {
        // The JVM default zone must match the Clock bean (TimeConfig.ZONE) before anything else
        // initializes: Hibernate binds every LocalDateTime against this default, as do its own
        // @CreationTimestamp/@UpdateTimestamp generators. When the two differed (UTC clock, EAT
        // host), clock-based values were stored shifted by the offset while generated ones were not.
        // With hibernate.jdbc.time_zone=UTC the database still holds UTC.
        TimeZone.setDefault(TimeZone.getTimeZone(TimeConfig.ZONE));
    }

    public static void main(String[] args) {
        SpringApplication.run(PayoutServiceApplication.class, args);
    }
}
