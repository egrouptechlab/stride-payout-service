package com.stride.payout.provider.safke.b2c;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodHandler;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.util.MsisdnNormalizer;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Prepares M-Pesa B2C destinations for either supported method alias. A valid request uses a B2C
 * shortcode, KES whole units, and a Kenyan mobile number; the normalized number is persisted and
 * reused for idempotency and provider submission. A {@code REVERSAL} request additionally requires
 * {@code accountReference} (the original transaction's receipt, &le;20 chars), carried through as
 * the destination's reference so the provider can be told which transaction to reverse.
 */
@Component
public class DarajaB2cMethodHandler implements PayoutMethodHandler {
    private static final Set<String> METHODS = Set.of("mobile_money", "mpesa");

    @Override
    public String providerCode() {
        return DarajaB2cProvider.CODE;
    }

    @Override
    public Set<String> supportedMethods() {
        return METHODS;
    }

    @Override
    public PayoutDestination prepareDestination(PayoutMethodRequest request, PayoutRoute route) {
        if (!"B2C_SHORTCODE".equals(route.getAccountType())) {
            throw new IllegalArgumentException("payout account does not support Daraja B2C");
        }
        return prepareReplayDestination(request);
    }

    @Override
    public PayoutDestination prepareReplayDestination(PayoutMethodRequest request) {
        if (!DarajaConstants.CURRENCY.equals(request.getCurrency())) {
            throw new IllegalArgumentException("Daraja B2C requires KES");
        }
        if (request.getAmount().stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("Daraja B2C requires a whole-unit amount");
        }
        String recipient = MsisdnNormalizer.normalize(request.getRecipientIdentifier(), "254", 9)
                .orElseThrow(() -> new IllegalArgumentException("invalid Kenyan payout recipient"));
        PayoutDestination.PayoutDestinationBuilder destination = PayoutDestination.builder()
                .recipientIdentifier(recipient)
                .destinationType("MOBILE_MONEY")
                .deliveryMethod("MOBILE_MONEY")
                .purpose("BUSINESS");
        if (request.getType() == PayoutType.REVERSAL) {
            destination.destinationReference(requireAccountReference(request));
        }
        return destination.build();
    }

    private String requireAccountReference(PayoutMethodRequest request) {
        String accountReference = request.getAccountReference();
        if (accountReference == null || accountReference.isBlank() || accountReference.length() > 20) {
            throw new IllegalArgumentException("a reversal requires the original transaction id");
        }
        return accountReference;
    }
}
