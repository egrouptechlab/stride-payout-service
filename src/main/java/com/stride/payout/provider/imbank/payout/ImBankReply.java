package com.stride.payout.provider.imbank.payout;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** HTTP status and the fields read from a MakePayment JSON reply. */
@Getter
@RequiredArgsConstructor
class ImBankReply {
    private final int status;
    private final String responseCode;
    private final String responseMessage;
    private final String targetTransactionId;

    @Override
    public String toString() { return "ImBankReply[status=" + status + ", redacted]"; }
}
