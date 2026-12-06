package com.stride.shared.config.security;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Binds the shared API key for dashboard configuration routes from {@code app.dashboard}.
 * The dashboard filter compares incoming credentials against this configured value.
 */
@Configuration
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.dashboard")
public class DashboardConfig {

    /** Blank fails startup: a blank key would let a blank {@code X-Dashboard-Api-Key} through. */
    @NotBlank
    private String apiKey;
}
