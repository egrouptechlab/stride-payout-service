package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Converts a committed payout command into Daraja's B2C request shape. It checks the configured
 * shortcode against the selected source, strips the leading plus from the recipient, and resolves
 * CommandID from the account's purpose mapping before any network call.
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
