package com.stride.payout.provider.imbank.config;

import lombok.Getter;
import lombok.Setter;

/** Gateway credentials and callback settings for one I&M source account. */
@Getter
@Setter
public class ImBankAccountSettings {
    private String accountNumber;
    private String consumerKey;
    private String consumerSecret;
    private String channelId;
    private String publicKey;
    private String senderName;
    private String callbackSecret;
    private long referenceOffset;

    @Override public String toString() { return "ImBankAccountSettings[redacted]"; }
}
