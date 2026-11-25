package com.stride.payout.provider.imbank.payout;

import com.stride.payout.provider.imbank.config.ImBankAccountSettings;

/** Sends one signed payment to the I&M gateway. */
interface ImBankGateway {
    ImBankReply pay(ImBankAccountSettings account, String reference, ImBankPayment payment);
}
