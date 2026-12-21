package com.stride.payout.provider.safke.b2c;

import lombok.Builder;
import lombok.AccessLevel;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Immediate response from Daraja's B2C submission API. A successful response supplies a
 * ConversationID for callback correlation; it does not prove that funds reached the recipient.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class DarajaB2cAck {
    @JsonProperty("ResponseCode")
    private String responseCode;
    @JsonProperty("ResponseDescription")
    private String responseDescription;
    @JsonProperty("ConversationID")
    private String conversationId;
    @JsonProperty("OriginatorConversationID")
    private String originatorConversationId;

    @Override
    public String toString() { return "DarajaB2cAck[redacted]"; }
}
