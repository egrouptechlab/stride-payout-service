package com.stride.payout.provider.imbank.payout;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;

import com.stride.payout.model.Bank;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodHandler;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.repository.BankRepository;
import com.stride.payout.util.MsisdnNormalizer;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Validates the five I&M payout methods and prepares their stored destination. Phone, till and
 * paybill are paid from the I&M account; account numbers go within I&M or over PesaLink.
 */
@Component
@RequiredArgsConstructor
public class ImBankMethodHandler implements PayoutMethodHandler {
    static final String OWN_BANK_CODE = "57";
    private static final BigDecimal PESALINK_LIMIT = new BigDecimal("1000000");
    private static final Set<String> METHODS =
            Set.of("mpesa", "mobile_money", "mpesa_till", "mpesa_paybill", "im_account", "pesalink");
    private static final Pattern SHORT_CODE = Pattern.compile("\\d{1,20}");
    private static final Pattern ACCOUNT_NUMBER = Pattern.compile("\\S{1,20}");
    private static final Pattern BANK_CODE = Pattern.compile("\\d{1,4}");
    private static final String PURPOSE = "BUSINESS";

    private final ImBankConfig config;
    private final BankRepository banks;

    @Override
    public String providerCode() {
        return ImBankProvider.CODE;
    }

    @Override
    public Set<String> supportedMethods() {
        return METHODS;
    }

    @Override
    public PayoutDestination prepareDestination(PayoutMethodRequest request, PayoutRoute route) {
        requireSource(route);
        return prepareDestination(request, true);
    }

    @Override
    public PayoutDestination prepareReplayDestination(PayoutMethodRequest request) {
        return prepareDestination(request, false);
    }

    private PayoutDestination prepareDestination(PayoutMethodRequest request, boolean requireActiveBank) {
        requireMoney(request);
        return switch (request.getMethod().toLowerCase(Locale.ROOT)) {
            case "mpesa_till" -> prepareTill(request);
            case "mpesa_paybill" -> preparePaybill(request);
            case "im_account" -> prepareBankDestination(request, OWN_BANK_CODE, requireActiveBank).build();
            case "pesalink" -> preparePesalink(request, requireActiveBank);
            default -> preparePhone(request);
        };
    }

    private void requireSource(PayoutRoute route) {
        if (!"BANK_ACCOUNT".equals(route.getAccountType())
                || config.findByAccountNumber(route.getSourceIdentifier()) == null) {
            throw new IllegalArgumentException("payout account is not configured for I&M");
        }
    }

    private void requireMoney(PayoutMethodRequest request) {
        if (!"KES".equals(request.getCurrency())) {
            throw new IllegalArgumentException("I&M payouts require KES");
        }
        if (request.getAmount().stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("I&M payouts require a whole-unit amount");
        }
    }

    private PayoutDestination preparePhone(PayoutMethodRequest request) {
        String recipient = MsisdnNormalizer.normalize(request.getRecipientIdentifier(), "254", 9)
                .orElseThrow(() -> new IllegalArgumentException("invalid Kenyan payout recipient"));
        return buildDestination(recipient, "MOBILE_MONEY").deliveryMethod("MOBILE_MONEY").build();
    }

    private PayoutDestination prepareTill(PayoutMethodRequest request) {
        return buildDestination(extractShortCode(request), "TILL").deliveryMethod("B2B").build();
    }

    private PayoutDestination preparePaybill(PayoutMethodRequest request) {
        String reference = request.getAccountReference();
        if (reference == null || reference.isBlank() || reference.length() > 40) {
            throw new IllegalArgumentException("paybill requires an accountReference of at most 40 characters");
        }
        return buildDestination(extractShortCode(request), "PAYBILL")
                .deliveryMethod("B2B")
                .destinationReference(reference)
                .build();
    }

    private PayoutDestination preparePesalink(PayoutMethodRequest request, boolean requireActiveBank) {
        String code = normalizeBankCode(request.getBankCode());
        if (OWN_BANK_CODE.equals(code)) {
            throw new IllegalArgumentException("use im_account to pay an I&M account");
        }
        if (request.getAmount().compareTo(PESALINK_LIMIT) >= 0) {
            throw new IllegalArgumentException("PesaLink amounts must be below 1000000");
        }
        return prepareBankDestination(request, code, requireActiveBank).deliveryMethod("PESALINK").build();
    }

    private PayoutDestination.PayoutDestinationBuilder prepareBankDestination(
            PayoutMethodRequest request, String code, boolean requireActiveBank) {
        String account = request.getRecipientIdentifier().strip();
        if (!ACCOUNT_NUMBER.matcher(account).matches()) {
            throw new IllegalArgumentException("account number must be 1 to 20 characters");
        }
        if (request.getRecipientName() == null || request.getRecipientName().isBlank()) {
            throw new IllegalArgumentException("recipientName is required for bank payouts");
        }
        var destination = buildDestination(account, "BANK_ACCOUNT").bankCode(code);
        if (requireActiveBank) destination.bankId(findBank(code).getId());
        return destination;
    }

    private PayoutDestination.PayoutDestinationBuilder buildDestination(String recipient, String type) {
        return PayoutDestination.builder().recipientIdentifier(recipient).destinationType(type).purpose(PURPOSE);
    }

    private String extractShortCode(PayoutMethodRequest request) {
        String code = request.getRecipientIdentifier().strip();
        if (!SHORT_CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("till and paybill numbers must be digits");
        }
        return code;
    }

    private String normalizeBankCode(String bankCode) {
        if (bankCode == null || !BANK_CODE.matcher(bankCode.strip()).matches()) {
            throw new IllegalArgumentException("a numeric bankCode is required");
        }
        return String.format(Locale.ROOT, "%02d", Integer.parseInt(bankCode.strip()));
    }

    private Bank findBank(String code) {
        return banks.findFirstByBankCodeAndStatusOrderByIdAsc(code, ACTIVE_STATUS)
                .orElseThrow(() -> new IllegalArgumentException("unknown or inactive bankCode"));
    }
}
