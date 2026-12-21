package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import java.util.Map;
import lombok.Getter;

/**
 * Validated settings for the shortcode selected by payout eligibility. The credential and callback
 * values are copied from configuration for one dispatch and omitted from diagnostic output.
 * {@code reversalResultUrl}/{@code reversalTimeoutUrl} skip the non-blank check the other callback
 * URLs get: they stay null for a shortcode that only sends, and are required only once a reversal
 * is actually attempted (see {@link com.stride.payout.provider.safke.config.DarajaB2cConfig}).
 */
@Getter
public class DarajaB2cAccount {
    private final String shortcode;
    private final String initiatorName;
    private final String securityCredential;
    private final String resultUrl;
    private final String timeoutUrl;
    private final String reversalResultUrl;
    private final String reversalTimeoutUrl;
    private final Map<String, String> commandIds;

    public DarajaB2cAccount(DarajaB2cAccountSettings settings) {
        shortcode = require(settings.getShortcode(), "shortcode");
        initiatorName = require(settings.getInitiatorName(), "initiatorName");
        securityCredential = require(settings.getSecurityCredential(), "securityCredential");
        resultUrl = require(settings.getResultUrl(), "resultUrl");
        timeoutUrl = require(settings.getTimeoutUrl(), "timeoutUrl");
        reversalResultUrl = settings.getReversalResultUrl();
        reversalTimeoutUrl = settings.getReversalTimeoutUrl();
        if (settings.getCommandIds() == null) throw new IllegalArgumentException("Daraja commandIds required");
        commandIds = Map.copyOf(settings.getCommandIds());
    }

    private String require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Daraja " + field + " required");
        return value;
    }

    @Override
    public String toString() { return "DarajaB2cAccount[shortcode=" + shortcode + ", credentials=redacted]"; }
}
