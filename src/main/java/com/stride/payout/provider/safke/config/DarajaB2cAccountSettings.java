package com.stride.payout.provider.safke.config;

import java.util.HashMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/**
 * Per-shortcode B2C credentials and callback URLs loaded from configuration. Command IDs map
 * payout purposes to Daraja operations; sensitive values are excluded from diagnostic output.
 */
@Getter
@Setter
public class DarajaB2cAccountSettings {
    private String shortcode;
    private String consumerKey;
    private String consumerSecret;
    private String initiatorName;
    private String securityCredential;
    private String resultUrl;
    private String timeoutUrl;
    private String reversalResultUrl;
    private String reversalTimeoutUrl;
    private Map<String, String> commandIds = new HashMap<>();
    @Override
    public String toString() { return "DarajaB2cAccountSettings[redacted]"; }
}
