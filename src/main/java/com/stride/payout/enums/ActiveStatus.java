package com.stride.payout.enums;

/**
 * Status of a configuration row that is either in use or switched off: charge types, webhook
 * endpoints, merchant payout account assignments and provider tariffs. Each state carries the
 * fixed label written to {@code status_description}.
 */
public enum ActiveStatus {
    ACTIVE("In use"),
    INACTIVE("Switched off; not used for new payouts");

    private final String description;

    ActiveStatus(String description) { this.description = description; }

    public String description() { return description; }
}
