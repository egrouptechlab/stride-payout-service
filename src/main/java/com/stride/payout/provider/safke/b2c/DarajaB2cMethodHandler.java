package com.stride.payout.provider.safke.b2c;

import static com.stride.payout.constants.PayoutConstants.B2C_SHORTCODE_ACCOUNT_TYPE;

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
 * the destination's reference so the provider can be told which transaction to reverse. A reversal
 * with no recipient (a C2B payer is known only by a hash) is a {@code TRANSACTION} destination whose
 * recipient is that original transaction: Daraja reverses it from the shortcode and needs no number.
 */
@Component
public class DarajaB2cMethodHandler implements PayoutMethodHandler {
    private static final Set<String> METHODS = Set.of("mobile_money", "mpesa");
    /** A reversal sent to its original transaction rather than to a phone number. */
    static final String TRANSACTION_DESTINATION = "TRANSACTION";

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
        if (!B2C_SHORTCODE_ACCOUNT_TYPE.equals(route.getAccountType())) {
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
        if (request.getType() == PayoutType.REVERSAL && isBlank(request.getRecipientIdentifier())) {
            String transactionId = requireAccountReference(request);
            return PayoutDestination.builder()
                    .recipientIdentifier(transactionId)
                    .destinationType(TRANSACTION_DESTINATION)
                    .deliveryMethod("MOBILE_MONEY")
                    .purpose("BUSINESS")
                    .destinationReference(transactionId)
                    .build();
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

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String requireAccountReference(PayoutMethodRequest request) {
        String accountReference = request.getAccountReference();
        if (accountReference == null || accountReference.isBlank() || accountReference.length() > 20) {
            throw new IllegalArgumentException("a reversal requires the original transaction id");
        }
        return accountReference;
    }
}
