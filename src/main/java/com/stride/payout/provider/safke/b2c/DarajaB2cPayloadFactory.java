package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Converts a committed payout command into Daraja's B2C request shape. It checks the configured
 * shortcode against the selected source, strips the leading plus from the recipient, and resolves
 * CommandID from the account's purpose mapping before any network call. A till or paybill payment
 * becomes Daraja's B2B request instead, with a fixed CommandID per destination.
 */
@Component
public class DarajaB2cPayloadFactory {
    public DarajaB2cRequest create(PayoutProviderRequest command, DarajaB2cAccount account) {
        validate(command, account);
        DarajaB2cRequest request = new DarajaB2cRequest();
        request.setInitiatorName(account.getInitiatorName());
        request.setSecurityCredential(account.getSecurityCredential());
        request.setCommandId(commandId(command, account));
        request.setAmount(command.getAmount().longValueExact());
        request.setPartyA(account.getShortcode());
        request.setPartyB(normalizeRecipientIdentifier(command));
        request.setRemarks(command.getReference());
        request.setQueueTimeOutUrl(account.getTimeoutUrl());
        request.setResultUrl(account.getResultUrl());
        request.setOccasion("");
        return request;
    }

    /** A payment to a till ({@code BusinessBuyGoods}) or a paybill ({@code BusinessPayBill}). */
    public DarajaB2bRequest createB2b(PayoutProviderRequest command, DarajaB2cAccount account) {
        validate(command, account);
        boolean paybill = "PAYBILL".equals(command.getDestinationType());
        if (!paybill && !"TILL".equals(command.getDestinationType())) {
            throw new IllegalArgumentException("Daraja B2B pays a till or a paybill");
        }
        DarajaB2bRequest request = new DarajaB2bRequest();
        request.setInitiator(account.getInitiatorName());
        request.setSecurityCredential(account.getSecurityCredential());
        request.setCommandId(paybill ? "BusinessPayBill" : "BusinessBuyGoods");
        request.setAmount(command.getAmount().longValueExact());
        request.setPartyA(account.getShortcode());
        request.setPartyB(command.getRecipientIdentifier());
        // A paybill is paid into the payee's account; a till has none, so it carries the payout's reference.
        request.setAccountReference(paybill ? requireAccount(command) : truncate(command.getReference()));
        request.setRemarks(command.getReference());
        request.setQueueTimeOutUrl(account.getTimeoutUrl());
        request.setResultUrl(account.getResultUrl());
        return request;
    }

    private String requireAccount(PayoutProviderRequest command) {
        String account = command.getAccountReference();
        if (account == null || account.isBlank()) {
            throw new IllegalArgumentException("a paybill payment requires the account it pays into");
        }
        return account;
    }

    private String truncate(String reference) {
        return reference.length() <= DarajaB2cMethodHandler.MAX_B2B_ACCOUNT_REFERENCE
                ? reference
                : reference.substring(0, DarajaB2cMethodHandler.MAX_B2B_ACCOUNT_REFERENCE);
    }

    private void validate(PayoutProviderRequest command, DarajaB2cAccount account) {
        command.validate();
        Objects.requireNonNull(account, "account");
        if (!DarajaConstants.CURRENCY.equals(command.getCurrency())) {
            throw new IllegalArgumentException("Daraja B2C requires KES");
        }
        if (!account.getShortcode().equals(command.getSourceIdentifier())) {
            throw new IllegalArgumentException("payout source does not match Daraja shortcode");
        }
        if (command.getReference().length() > 100) {
            throw new IllegalArgumentException("remarks exceed 100 characters");
        }
    }

    private String normalizeRecipientIdentifier(PayoutProviderRequest command) {
        String recipient = command.getRecipientIdentifier().replaceFirst("^\\+", "");
        if (!recipient.matches("254[0-9]{9}")) {
            throw new IllegalArgumentException("invalid Kenyan recipient");
        }
        return recipient;
    }

    private String commandId(PayoutProviderRequest command, DarajaB2cAccount account) {
        String commandId = account.getCommandIds().get(command.getPurpose());
        if (commandId == null || commandId.isBlank()) {
            throw new IllegalArgumentException("unsupported Daraja purpose: " + command.getPurpose());
        }
        return commandId;
    }
}
