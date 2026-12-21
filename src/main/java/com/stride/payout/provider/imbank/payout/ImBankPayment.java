package com.stride.payout.provider.imbank.payout;

import java.util.Map;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** One MakePayment call: its service name, the signed amount string, and the JSON body. */
@Getter
@RequiredArgsConstructor
class ImBankPayment {
    private final String serviceName;
    private final String amount;
    private final Map<String, Object> body;

    @Override
    public String toString() { return "ImBankPayment[serviceName=" + serviceName + ", redacted]"; }
}
