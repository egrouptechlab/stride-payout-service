package com.stride.payout.provider.safke.reversal;

import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.safke.b2c.DarajaB2cAccount;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Converts a committed reversal command into Daraja's TransactionReversal request shape. It checks
 * the configured shortcode against the selected source and that an original transaction id is
 * present before any network call.
 */
@Component
public class DarajaReversalPayloadFactory {
    /** Daraja's only reversal command; nothing in this service selects another. */
    private static final String COMMAND_ID = "TransactionReversal";
    /** Daraja's fixed "shortcode" receiver identifier type for a TransactionReversal. */
    private static final String RECEIVER_IDENTIFIER_TYPE_SHORTCODE = "11";

    public DarajaReversalRequest create(PayoutProviderRequest command, DarajaB2cAccount account) {
        validate(command, account);
        DarajaReversalRequest request = new DarajaReversalRequest();
        request.setInitiator(account.getInitiatorName());
        request.setSecurityCredential(account.getSecurityCredential());
        request.setCommandId(COMMAND_ID);
        request.setTransactionId(command.getAccountReference());
        request.setAmount(command.getAmount().longValueExact());
        request.setReceiverParty(account.getShortcode());
        request.setReceiverIdentifierType(RECEIVER_IDENTIFIER_TYPE_SHORTCODE);
        request.setResultUrl(account.getReversalResultUrl());
        request.setQueueTimeOutUrl(account.getReversalTimeoutUrl());
        request.setRemarks(command.getReference());
        return request;
    }

    private void validate(PayoutProviderRequest command, DarajaB2cAccount account) {
        command.validate();
        Objects.requireNonNull(account, "account");
        if (!DarajaConstants.CURRENCY.equals(command.getCurrency())) {
            throw new IllegalArgumentException("Daraja reversal requires KES");
        }
        if (!account.getShortcode().equals(command.getSourceIdentifier())) {
            throw new IllegalArgumentException("payout source does not match Daraja shortcode");
        }
        if (command.getReference().length() > 100) {
            throw new IllegalArgumentException("remarks exceed 100 characters");
        }
        if (command.getAccountReference() == null || command.getAccountReference().isBlank()) {
            throw new IllegalArgumentException("a reversal requires the original transaction id");
        }
    }
}
