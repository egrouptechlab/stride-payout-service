package com.stride.payout.messaging.consume;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Identity's {@code merchant.feature.changed} payload for the COLLECTION feature.
 * Legal name and phone number are accepted but not persisted by merchant sync.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantFeatureChangedEvent {
    @JsonProperty("version")
    private Long version;
    @JsonProperty("merchant")
    private MerchantPayload merchant;
}
