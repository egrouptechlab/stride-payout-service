package com.stride.payout.messaging.consume;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Organisation fields carried by Identity's merchant change event. Synchronization uses the ID,
 * trading name, email, country, and status; legal name and phone remain message-only data.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantPayload {
    @JsonProperty("organisation_id")
    private Long organisationId;
    @JsonProperty("legal_name")
    private String legalName;
    @JsonProperty("trading_name")
    private String tradingName;
    @JsonProperty("email")
    private String email;
    @JsonProperty("phone_number")
    private String phoneNumber;
    @JsonProperty("country_code")
    private String countryCode;
    @JsonProperty("currency_code")
    private String currencyCode;
    @JsonProperty("identity_status")
    private String identityStatus;
}
