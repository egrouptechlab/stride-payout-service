package com.stride.payout.provider.imbank.payout;

import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Builds the I&M MakePayment payload for each destination type. */
@Component
class ImBankPaymentFactory {
    private static final int MAX_NARRATION = 50;
    private static final int MAX_NAME = 100;

    ImBankPayment create(PayoutProviderRequest request, ImBankAccountSettings account) {
        String amount = request.getAmount().stripTrailingZeros().toPlainString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", Map.of("senderAccountNo", request.getSourceIdentifier(),
                "senderName", account.getSenderName()));
        return switch (request.getDestinationType()) {
            case "MOBILE_MONEY" -> mobile(request, amount, body, "MPESA_B2C",
                    "TransferFromBankToCustomer", "1", recipient(request));
            case "TILL" -> mobile(request, amount, body, "MPESA_B2B_TILL",
                    "FSItoMerchant", "2", request.getRecipientIdentifier());
            case "PAYBILL" -> mobile(request, amount, body, "MPESA_B2B_PAYBILL",
                    "FSItoPayBill", "4", request.getRecipientIdentifier());
            case "BANK_ACCOUNT" -> bank(request, amount, body);
            default -> throw new IllegalArgumentException("unsupported I&M destination");
        };
    }

    private String recipient(PayoutProviderRequest request) {
        String recipient = request.getRecipientIdentifier().replace("+", "");
        if (!recipient.matches("254[0-9]{9}")) {
            throw new IllegalArgumentException("invalid Kenyan recipient");
        }
        return recipient;
    }

    private ImBankPayment mobile(PayoutProviderRequest request, String amount, Map<String, Object> body,
                                 String eventId, String commandId, String identifierType, String identifier) {
        Map<String, Object> payment = new LinkedHashMap<>();
        payment.put("commandID", commandId);
        payment.put("receiverPartyIdentifierType", identifierType);
        payment.put("receiverPartyIdentifier", identifier);
        if (request.getAccountReference() != null) {
            payment.put("receiverPartyAccountReference", request.getAccountReference());
        }
        body.put("trandetails", details(request, amount, eventId));
        body.put("mobilemoneypayment", payment);
        return new ImBankPayment("MpesaPayment", amount, body);
    }

    private ImBankPayment bank(PayoutProviderRequest request, String amount, Map<String, Object> body) {
        boolean withinBank = ImBankMethodHandler.OWN_BANK_CODE.equals(request.getBankCode());
        Map<String, Object> receiver = new LinkedHashMap<>();
        receiver.put("receiverAccountNo", request.getRecipientIdentifier());
        receiver.put("receiverAccountFullName", truncate(request.getRecipientName(), MAX_NAME));
        if (!withinBank) receiver.put("receiverBankCode", request.getBankCode());
        body.put("receiver", receiver);
        body.put("trandetails", details(request, amount, withinBank ? "FUND_TRF_WIB" : "KITS_P2P_A2A"));
        if (!withinBank) body.put("pesalinkpayment", Map.of("payTo", "ACCOUNT"));
        return new ImBankPayment(withinBank ? "WithinBankAccountTransfer" : "PesalinkPayment", amount, body);
    }

    private Map<String, Object> details(PayoutProviderRequest request, String amount, String eventId) {
        String narration = truncate(request.getReference().strip().replaceAll("\\s+", " "), MAX_NARRATION);
        return Map.of("transAmount", amount, "tranCCY", "KES", "narration", narration, "eventID", eventId);
    }

    private String truncate(String value, int length) {
        return value.substring(0, Math.min(value.length(), length));
    }
}
