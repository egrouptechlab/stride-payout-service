package com.stride.payout.provider.safke.b2c;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/**
 * Outbound Daraja B2B JSON: a payment from the B2C shortcode to a till or paybill. Field names follow
 * Daraja, including its spelling of {@code RecieverIdentifierType}. Its diagnostic representation hides
 * the security credential.
 */
@Getter
@Setter
public class DarajaB2bRequest {
    /** Daraja's identifier type for a business shortcode, on both sides of a B2B payment. */
    static final String SHORTCODE_IDENTIFIER = "4";

    @JsonProperty("Initiator")
    private String initiator;
    @JsonProperty("SecurityCredential")
    private String securityCredential;
    @JsonProperty("CommandID")
    private String commandId;
    @JsonProperty("SenderIdentifierType")
    private String senderIdentifierType = SHORTCODE_IDENTIFIER;
    @JsonProperty("RecieverIdentifierType")
    private String receiverIdentifierType = SHORTCODE_IDENTIFIER;
    @JsonProperty("Amount")
    private long amount;
    @JsonProperty("PartyA")
    private String partyA;
    @JsonProperty("PartyB")
    private String partyB;
    @JsonProperty("AccountReference")
    private String accountReference;
    @JsonProperty("Remarks")
    private String remarks;
    @JsonProperty("QueueTimeOutURL")
    private String queueTimeOutUrl;
    @JsonProperty("ResultURL")
    private String resultUrl;
    @Override
    public String toString() { return "DarajaB2bRequest[redacted]"; }
}
