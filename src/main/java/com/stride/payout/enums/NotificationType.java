package com.stride.payout.enums;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Names the delivery channel sent to the Communication Service. These values are part of the
 * shared communication queue's message contract (same values Collection sends) and must remain
 * stable for downstream consumers.
 */
public enum NotificationType {
    SMS,
    @JsonProperty("Email")
    EMAIL,
    @JsonProperty("Whatsapp")
    WHATSAPP
}
