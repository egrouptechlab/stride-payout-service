package com.stride.payout.provider.spi;

import lombok.AllArgsConstructor;
import lombok.Getter;
import java.math.BigDecimal;

/**
 * Definitive provider result matched to a payout attempt by its source account and correlation
 * ID. A successful result includes the provider receipt and amount so persistence can reject an
 * amount mismatch before marking the payout settled. Failure results need only a result code.
 */
@Getter
@AllArgsConstructor
public class ProviderCallbackResult {
    private final String providerCorrelationId;
    private final ProviderCallbackOutcome outcome;
    private final String providerTransactionId;
    private final String resultCode;
    private final String description;
    private final BigDecimal amount;

    @Override public String toString() { return "ProviderCallbackResult[outcome=" + outcome + ", redacted]"; }
}
