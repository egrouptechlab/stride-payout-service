package com.stride.payout.provider.imbank.config;

import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * I&M gateway settings under app.providers.im-ke, with account entries resolved by source account
 * number. Disabling stops every send; configured accounts still accept callbacks and replays of
 * payouts already submitted.
 * An enabled configuration is validated at startup.
 */
@Configuration
@Getter
@Setter
@ConfigurationProperties(prefix = "app.providers.im-ke")
public class ImBankConfig {
    public static final int MIN_SECRET_LENGTH = 32;
    private boolean enabled;
    private String baseUrl = "";
    private String tokenPath = "/KEOAuthTokenService/1.0/GetToken";
    private String paymentPath = "/KEPaymentGatewayService/1.0/MakePayment";
    private int tokenTimeoutMs = 20_000;
    private int paymentTimeoutMs = 90_000;
    private Map<String, ImBankAccountSettings> accounts = new HashMap<>();

    public ImBankAccountSettings findByAccountNumber(String accountNumber) {
        if (blank(accountNumber)) return null;
        return accounts.values().stream()
                .filter(account -> Objects.equals(account.getAccountNumber(), accountNumber))
                .findFirst().orElse(null);
    }

    @PostConstruct
    void validate() {
        if (!enabled) return;
        if (blank(baseUrl) || accounts.isEmpty()) {
            throw new IllegalArgumentException("I&M configuration incomplete");
        }
        Set<String> numbers = new HashSet<>();
        for (ImBankAccountSettings account : accounts.values()) {
            if (!complete(account) || !numbers.add(account.getAccountNumber())) {
                throw new IllegalArgumentException("I&M account configuration incomplete or duplicated");
            }
        }
    }

    private boolean complete(ImBankAccountSettings account) {
        return !blank(account.getAccountNumber()) && !blank(account.getConsumerKey())
                && !blank(account.getConsumerSecret()) && !blank(account.getChannelId())
                && !blank(account.getPublicKey()) && !blank(account.getSenderName())
                && !blank(account.getCallbackSecret())
                && account.getCallbackSecret().length() >= MIN_SECRET_LENGTH;
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }
}
