package com.stride.payout.provider.safke.b2c;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * OAuth response used by the Daraja gateway to obtain an access token and lifetime. The token is
 * excluded from diagnostic output to avoid exposing credentials through request logs.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DarajaOAuthResponse {
    @JsonProperty("access_token")
    private String accessToken;
    @JsonProperty("expires_in")
    private String expiresIn;
    @Override
    public String toString() { return "DarajaOAuthResponse[redacted]"; }
}
