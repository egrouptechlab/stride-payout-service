package com.stride.payout.provider.safke.b2c;

import lombok.extern.slf4j.Slf4j;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.ProviderValidationException;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.shared.util.FailureSummary;
import java.util.Objects;

/**
 * Translates a prepared payout into a Safaricom B2C request and classifies the immediate reply.
 * ResponseCode 0 means Safaricom queued the request, not that money was delivered; a missing
 * acknowledgement or transport error leaves the outcome uncertain until provider evidence arrives.
 */
@Slf4j
public class DarajaB2cProvider implements PayoutProvider {
    private final DarajaB2cAccountResolver accounts;
    private final DarajaB2cPayloadFactory payloads;
    private final DarajaB2cGateway gateway;

    private final boolean enabled;
    private final boolean reversalEnabled;

    public DarajaB2cProvider(DarajaB2cAccountResolver accounts, DarajaB2cPayloadFactory payloads,
                             DarajaB2cGateway gateway) {
        this(accounts, payloads, gateway, true);
    }

    DarajaB2cProvider(DarajaB2cAccountResolver accounts, DarajaB2cPayloadFactory payloads,
                      DarajaB2cGateway gateway, boolean enabled) {
        this(accounts, payloads, gateway, enabled, false);
    }

    DarajaB2cProvider(DarajaB2cAccountResolver accounts, DarajaB2cPayloadFactory payloads,
                      DarajaB2cGateway gateway, boolean enabled, boolean reversalEnabled) {
        this.accounts = Objects.requireNonNull(accounts);
        this.payloads = Objects.requireNonNull(payloads);
        this.gateway = Objects.requireNonNull(gateway);
        this.enabled = enabled;
        this.reversalEnabled = reversalEnabled;
    }

    @Override public String providerCode() { return "SAF_KE"; }

    @Override
    public boolean sendingDisabled() {
        return !enabled;
    }

    @Override
    public boolean sendingDisabled(PayoutType type) {
        return type == PayoutType.REVERSAL ? !reversalEnabled : !enabled;
    }

    @Override
    public ProviderDispatchResult dispatch(PayoutProviderRequest command) {
        if (!enabled) {
            throw new PreDispatchException(new IllegalStateException("Daraja B2C payouts are disabled"));
        }
        DarajaB2cAccount account;
        DarajaB2cRequest request;
        try {
            account = accounts.resolve(command.getSourceIdentifier());
            request = payloads.create(command, account);
        } catch (IllegalArgumentException invalid) {
            throw new ProviderValidationException(invalid);
        }
        try {
            DarajaB2cAck acknowledgement = gateway.submit(request, account);
            log.info("[Daraja][Reply] Daraja acknowledged the request (responseCode 0 means queued, not paid). "
                    + "payoutId={}, responseCode={}, conversationId={}",
                    command.getPayoutId(),
                    acknowledgement == null ? null : acknowledgement.getResponseCode(),
                    acknowledgement == null ? null : acknowledgement.getConversationId());
            return classifyAcknowledgement(acknowledgement);
        } catch (DarajaTransportException e) {
            log.warn("[Daraja][NoReply] No usable reply from Daraja, so money may have moved; payout will be "
                    + "UNKNOWN and not resent. payoutId={}, failure={}",
                    command.getPayoutId(), FailureSummary.of(e));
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
