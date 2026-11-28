package com.stride;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Starts the payout service and discovers components in the payout, platform, and shared packages.
 * Keeping the application class at this package root includes all three areas in component scanning.
 */
@SpringBootApplication
public class PayoutServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PayoutServiceApplication.class, args);
    }
}
