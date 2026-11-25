package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import java.util.Objects;

/**
 * Translates a prepared payout into a Safaricom B2C request and classifies the immediate reply.
 * ResponseCode 0 means Safaricom queued the request, not that money was delivered; a missing
 * acknowledgement or transport error leaves the outcome uncertain until provider evidence arrives.
 */
public class DarajaB2cProvider implements PayoutProvider {
    private final DarajaB2cAccountResolver accounts;
    private final DarajaB2cPayloadFactory payloads;
    private final DarajaB2cGateway gateway;

    public DarajaB2cProvider(DarajaB2cAccountResolver accounts, DarajaB2cPayloadFactory payloads,
                         DarajaB2cGateway gateway) {
        this.accounts = Objects.requireNonNull(accounts);
        this.payloads = Objects.requireNonNull(payloads);
        this.gateway = Objects.requireNonNull(gateway);
    }

    @Override public String code() { return "SAF_KE"; }

    @Override
    public ProviderDispatchResult dispatch(PayoutProviderRequest command) {
        DarajaB2cAccount account = accounts.resolve(command.getSourceIdentifier());
        DarajaB2cRequest request = payloads.create(command, account);
        try {
            return classifyAcknowledgement(gateway.submit(request, account));
        } catch (DarajaTransportException e) {
            return new UncertainPayout("provider transport outcome unknown");
        }
    }

    private ProviderDispatchResult classifyAcknowledgement(DarajaB2cAck acknowledgement) {
        if (acknowledgement == null) return new UncertainPayout("empty provider acknowledgement");
        if (!hasResponseCode(acknowledgement)) {
            return new UncertainPayout("provider acknowledgement lacks ResponseCode");
        }
        if (!"0".equals(acknowledgement.getResponseCode())) {
            return rejection(acknowledgement);
        }
        if (!hasConversationId(acknowledgement)) {
            return new UncertainPayout("provider accepted without ConversationID");
        }
        return new AcceptedPayout(acknowledgement.getConversationId());
    }

    private boolean hasResponseCode(DarajaB2cAck acknowledgement) {
        String responseCode = acknowledgement.getResponseCode();
        return responseCode != null && !responseCode.isBlank() && responseCode.length() <= 40;
    }

    private ProviderDispatchResult rejection(DarajaB2cAck acknowledgement) {
        String description = acknowledgement.getResponseDescription();
        String safeDescription = description == null ? null
                : description.substring(0, Math.min(description.length(), 255));
        return new RejectedPayout(acknowledgement.getResponseCode(), safeDescription);
    }

    private boolean hasConversationId(DarajaB2cAck acknowledgement) {
        String conversationId = acknowledgement.getConversationId();
        return conversationId != null && !conversationId.isBlank() && conversationId.length() <= 64;
    }
}
