package com.stride.shared.config.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Shared secret used only by Identity when synchronizing merchant snapshots into Payout. */
@Configuration
@Getter
@Setter
@ConfigurationProperties(prefix = "app.auth.identity")
public class IdentityServiceTokenConfig {
    private String syncToken = "";
}
