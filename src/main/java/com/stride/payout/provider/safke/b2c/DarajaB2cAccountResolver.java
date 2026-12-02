package com.stride.payout.provider.safke.b2c;

/**
 * Locates credentials for the source shortcode chosen by payout eligibility. A missing mapping
 * fails before the outbound B2C request is sent.
 */
public interface DarajaB2cAccountResolver {
    DarajaB2cAccount resolve(String sourceIdentifier);
}
