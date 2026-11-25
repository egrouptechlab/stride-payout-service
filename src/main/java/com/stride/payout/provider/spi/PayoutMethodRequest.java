package com.stride.payout.provider.spi;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Recipient and requested money passed to a method handler before charges are calculated. The
 * handler can apply provider limits without depending on the merchant API or Collection event DTO.
 */
@Getter
@RequiredArgsConstructor
public class PayoutMethodRequest {
    private final String recipientIdentifier;
    private final BigDecimal amount;
    private final String currency;
}
