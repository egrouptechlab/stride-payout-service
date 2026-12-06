package com.stride.payout.config;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Merchant notification on a successful payout. Off by default: enabling it sends real messages
 * to merchants through the Communication Service.
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "app.payout-notification")
@Validated
public class PayoutNotificationConfig {
    private boolean enabled;
    @NotBlank
    private String senderName = "Stride Pay";
}
