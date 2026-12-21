package com.stride.payout.provider.safke.callback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Daraja's nested B2C result. ConversationID links it to the first provider attempt; ResultCode
 * distinguishes success from failure. Success also needs a receipt and TransactionAmount from
 * ResultParameters before the payout can be settled.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DarajaResult {
    @JsonProperty("ResultCode")
    private String resultCode;
    @JsonProperty("ResultDesc")
    private String resultDescription;
    @JsonProperty("ConversationID")
    private String conversationId;
    @JsonProperty("OriginatorConversationID")
    private String originatorConversationId;
    @JsonProperty("TransactionID")
    private String transactionId;
    @JsonProperty("ResultParameters")
    private DarajaResultParameters resultParameters;
    @Override
    public String toString() { return "DarajaResult[redacted]"; }
}
