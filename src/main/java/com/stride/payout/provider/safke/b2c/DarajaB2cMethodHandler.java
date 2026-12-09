package com.stride.payout.provider.safke.b2c;

import static com.stride.payout.constants.PayoutConstants.B2C_SHORTCODE_ACCOUNT_TYPE;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodHandler;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.util.MsisdnNormalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Prepares M-Pesa B2C destinations for either supported method alias. A valid request uses a B2C
 * shortcode, KES whole units, and a Kenyan mobile number; the normalized number is persisted and
 * reused for idempotency and provider submission. A {@code REVERSAL} request additionally requires
 * {@code accountReference} (the original transaction's receipt, &le;20 chars), carried through as
 * the destination's reference so the provider can be told which transaction to reverse. A reversal
 * with no recipient (a C2B payer is known only by a hash) is a {@code TRANSACTION} destination whose
 * recipient is that original transaction: Daraja reverses it from the shortcode and needs no number.
 * <p>
 * The same shortcode also pays a till ({@code mpesa_till}) or a paybill ({@code mpesa_paybill}) through
 * Daraja B2B; a paybill needs the account it pays into, at most {@value #MAX_B2B_ACCOUNT_REFERENCE}
 * characters as Daraja allows.
 */
@Component
public class DarajaB2cMethodHandler implements PayoutMethodHandler {
    static final String TILL_METHOD = "mpesa_till";
    static final String PAYBILL_METHOD = "mpesa_paybill";
    private static final Set<String> METHODS = Set.of("mobile_money", "mpesa", TILL_METHOD, PAYBILL_METHOD);
    static final int MAX_B2B_ACCOUNT_REFERENCE = 13;
    private static final Pattern SHORT_CODE = Pattern.compile("\\d{1,20}");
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
        String method = request.getMethod() == null ? "" : request.getMethod().toLowerCase(Locale.ROOT);
        if (TILL_METHOD.equals(method)) {
            return businessDestination(request, "TILL").build();
        }
        if (PAYBILL_METHOD.equals(method)) {
            String account = request.getAccountReference();
            if (isBlank(account) || account.strip().length() > MAX_B2B_ACCOUNT_REFERENCE) {
                throw new IllegalArgumentException("an M-Pesa paybill payment requires an accountReference of at most "
                        + MAX_B2B_ACCOUNT_REFERENCE + " characters");
            }
            return businessDestination(request, "PAYBILL").destinationReference(account.strip()).build();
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

    private PayoutDestination.PayoutDestinationBuilder businessDestination(PayoutMethodRequest request, String type) {
        String code = isBlank(request.getRecipientIdentifier()) ? "" : request.getRecipientIdentifier().strip();
        if (!SHORT_CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("till and paybill numbers must be digits");
        }
        return PayoutDestination.builder()
                .recipientIdentifier(code)
                .destinationType(type)
                .deliveryMethod("B2B")
                .purpose("BUSINESS");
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
