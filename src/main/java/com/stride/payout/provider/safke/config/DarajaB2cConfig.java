package com.stride.payout.provider.safke.config;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.context.annotation.Configuration;

/**
 * Daraja connection and B2C account settings under app.providers.saf-ke. Accounts are listed under
 * app.providers.saf-ke.paybills.&lt;name&gt; (payout1, ...), the same shape as Collection Service. They
 * are resolved by shortcode at dispatch; validation rejects incomplete credentials, callback URLs,
 * or duplicate shortcodes before they can be used for a provider call.
 */
@Configuration
@Getter
@Setter
@ConfigurationProperties(prefix = "app.providers.saf-ke")
public class DarajaB2cConfig {
    private String baseUrl = "";
    private String oauthPath = "/oauth/v1/generate?grant_type=client_credentials";
    private String b2cPaymentPath = "/mpesa/b2c/v1/paymentrequest";
    private String reversalPath = "/mpesa/reversal/v1/request";
    private int timeoutMs = 10_000;
    /** Off unless switched on. While off nothing is sent; callbacks are still processed. */
    private boolean b2cEnabled;
    /** Independent of {@code b2cEnabled}. Off unless switched on; while off nothing is sent. */
    private boolean reversalEnabled;

    @NestedConfigurationProperty
    private Map<String, DarajaB2cAccountSettings> paybills = new HashMap<>();

    public DarajaB2cAccountSettings findByShortcode(String shortcode) {
        return paybills.values().stream()
                .filter(account -> Objects.equals(account.getShortcode(), shortcode))
                .findFirst().orElse(null);
    }

    public void validateEnabled() {
        if (!validConnectionSettings()) {
            throw new IllegalArgumentException("Daraja B2C configuration incomplete");
        }
        Set<String> shortcodes = new HashSet<>();
        for (DarajaB2cAccountSettings account : paybills.values()) {
            if (!validAccount(account) || !shortcodes.add(account.getShortcode())) {
                throw new IllegalArgumentException("Daraja B2C account configuration incomplete or duplicated");
            }
        }
    }

    private boolean validConnectionSettings() {
        return !blank(baseUrl) && !blank(oauthPath) && !blank(b2cPaymentPath)
                && timeoutMs > 0 && !paybills.isEmpty();
    }

    private boolean validAccount(DarajaB2cAccountSettings account) {
        boolean valid = account != null && !blank(account.getShortcode())
                && !blank(account.getConsumerKey()) && !blank(account.getConsumerSecret())
                && !blank(account.getInitiatorName()) && !blank(account.getSecurityCredential())
                && !blank(account.getResultUrl()) && !blank(account.getTimeoutUrl())
                && account.getCommandIds() != null
                && !account.getCommandIds().isEmpty();
        if (valid && reversalEnabled) {
            valid = !blank(account.getReversalResultUrl()) && !blank(account.getReversalTimeoutUrl());
        }
        return valid;
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }
}
