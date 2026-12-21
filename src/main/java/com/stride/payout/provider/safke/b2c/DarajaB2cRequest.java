package com.stride.payout.provider.safke.b2c;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/**
 * Outbound Daraja B2C JSON, including the sending shortcode, recipient, amount, and callback URLs.
 * Its diagnostic representation hides the security credential and recipient number.
 */
@Getter
@Setter
public class DarajaB2cRequest {
    @JsonProperty("InitiatorName")
    private String initiatorName;
    @JsonProperty("SecurityCredential")
    private String securityCredential;
    @JsonProperty("CommandID")
    private String commandId;
    @JsonProperty("Amount")
    private long amount;
    @JsonProperty("PartyA")
    private String partyA;
    @JsonProperty("PartyB")
    private String partyB;
    @JsonProperty("Remarks")
    private String remarks;
    @JsonProperty("QueueTimeOutURL")
    private String queueTimeOutUrl;
    @JsonProperty("ResultURL")
    private String resultUrl;
    @JsonProperty("Occasion")
    private String occasion;
    @Override
    public String toString() { return "DarajaB2cRequest[redacted]"; }
}
