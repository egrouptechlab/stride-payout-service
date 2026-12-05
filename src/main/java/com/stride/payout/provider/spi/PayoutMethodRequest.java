package com.stride.payout.provider.spi;

import com.stride.payout.enums.PayoutType;
import lombok.NonNull;
import lombok.Builder;
import java.math.BigDecimal;
import lombok.Getter;

/**
 * Request values a method handler validates. Bank code and account reference apply only to the
 * methods that need them and are otherwise null.
 */
@Getter
@Builder
public class PayoutMethodRequest {
    @NonNull private final String recipientIdentifier;
    @NonNull private final BigDecimal amount;
    @NonNull private final String currency;
    private final String method;
    private final String recipientName;
    private final String bankCode;
    private final String accountReference;
    private final PayoutType type;
}
