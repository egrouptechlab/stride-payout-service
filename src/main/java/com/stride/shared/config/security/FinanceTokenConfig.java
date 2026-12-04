package com.stride.shared.config.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

/**
 * Binds the shared secret Finance presents on every call to Payout's {@code /payout/**} routes,
 * from {@code app.auth.finance.token}. Finance is the only service allowed to ask Payout to price or
 * send a payout, because it holds the funds first. A blank token closes those routes to everyone, so a
 * missing secret fails closed instead of leaving them open to any caller with merchant headers.
 */
@Configuration
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.auth.finance")
public class FinanceTokenConfig {
    private String token = "";
}
