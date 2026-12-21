package com.stride.payout.provider.safke.reversal;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/**
 * Outbound Daraja TransactionReversal JSON. Its diagnostic representation hides the security
 * credential. {@code receiverIdentifierType} keeps that name despite Daraja's own misspelled JSON
 * key ({@code RecieverIdentifierType}) — Daraja's misspelling, not ours.
 */
@Getter
@Setter
public class DarajaReversalRequest {
    @JsonProperty("Initiator")
    private String initiator;
    @JsonProperty("SecurityCredential")
    private String securityCredential;
    @JsonProperty("CommandID")
    private String commandId;
    @JsonProperty("TransactionID")
    private String transactionId;
    @JsonProperty("Amount")
    private long amount;
    @JsonProperty("ReceiverParty")
    private String receiverParty;
    @JsonProperty("RecieverIdentifierType")
    private String receiverIdentifierType;
    @JsonProperty("ResultURL")
    private String resultUrl;
    @JsonProperty("QueueTimeOutURL")
    private String queueTimeOutUrl;
    @JsonProperty("Remarks")
    private String remarks;
    @Override
    public String toString() { return "DarajaReversalRequest[redacted]"; }
}
