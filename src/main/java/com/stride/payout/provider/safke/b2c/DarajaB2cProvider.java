package com.stride.payout.provider.safke.b2c;

import lombok.extern.slf4j.Slf4j;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.safke.reversal.DarajaReversalGateway;
import com.stride.payout.provider.safke.reversal.DarajaReversalPayloadFactory;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.ProviderValidationException;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.shared.util.FailureSummary;
import java.util.function.BiFunction;
import lombok.RequiredArgsConstructor;

/**
 * Translates a prepared payout into a Safaricom B2C request (B2B for a till or paybill) and classifies the immediate reply.
 * ResponseCode 0 means Safaricom queued the request, not that money was delivered; a missing
 * acknowledgement or transport error leaves the outcome uncertain until provider evidence arrives.
 */
@RequiredArgsConstructor
@Slf4j
public class DarajaB2cProvider implements PayoutProvider {
    static final String CODE = "SAF_KE";

    private final DarajaB2cAccountResolver accounts;
    private final DarajaB2cPayloadFactory payloads;
    private final DarajaB2cGateway gateway;
    private final DarajaReversalPayloadFactory reversalPayloads;
    private final DarajaReversalGateway reversalGateway;

    private final boolean enabled;
    private final boolean reversalEnabled;

    @Override
    public String providerCode() { return CODE; }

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
        if (sendingDisabled(command.getType())) {
            throw new ProviderDisabledException(providerCode());
        }
        return command.getType() == PayoutType.REVERSAL ? dispatchReversal(command) : dispatchB2c(command);
    }

    private ProviderDispatchResult dispatchB2c(PayoutProviderRequest command) {
        String destination = command.getDestinationType();
        if ("TILL".equals(destination) || "PAYBILL".equals(destination)) {
            return dispatch(command, payloads::createB2b, gateway::submitB2b);
        }
        return dispatch(command, payloads::create, gateway::submit);
    }

    private ProviderDispatchResult dispatchReversal(PayoutProviderRequest command) {
        return dispatch(command, reversalPayloads::create, reversalGateway::submit);
    }

    /** Resolves the account, builds one request via {@code payloadFactory}, and submits it via
     *  {@code submit}; a transport failure after submission leaves the outcome uncertain rather
     *  than risk a second payout. */
    private <T> ProviderDispatchResult dispatch(PayoutProviderRequest command,
            BiFunction<PayoutProviderRequest, DarajaB2cAccount, T> payloadFactory,
            BiFunction<T, DarajaB2cAccount, DarajaB2cAck> submit) {
        DarajaB2cAccount account;
        T request;
        try {
            account = accounts.resolve(command.getSourceIdentifier());
            request = payloadFactory.apply(command, account);
        } catch (IllegalArgumentException invalid) {
            throw new ProviderValidationException(invalid);
        }
        try {
            DarajaB2cAck acknowledgement = submit.apply(request, account);
            logAcknowledgement(command, acknowledgement);
            return classifyAcknowledgement(acknowledgement);
        } catch (DarajaTransportException e) {
            return uncertain(command, e);
        }
    }

    /** Says what Daraja's answer means, in step with {@link #classifyAcknowledgement}: only responseCode 0 is queued. */
    private void logAcknowledgement(PayoutProviderRequest command, DarajaB2cAck acknowledgement) {
        String responseCode = acknowledgement == null ? null : acknowledgement.getResponseCode();
        String description = acknowledgement == null ? null : acknowledgement.getResponseDescription();
        String conversationId = acknowledgement == null ? null : acknowledgement.getConversationId();
        if (DarajaConstants.SUCCESS_RESULT_CODE.equals(responseCode)) {
            log.info("[Daraja][Reply] Daraja queued the request; queued, not paid, and the result arrives by "
                    + "callback. payoutId={}, responseCode={}, conversationId={}",
                    command.getPayoutId(), responseCode, conversationId);
        } else if (acknowledgement == null || !hasResponseCode(acknowledgement)) {
            log.warn("[Daraja][Reply] Daraja answered without a usable responseCode, so the outcome is unknown. "
                    + "payoutId={}, responseCode={}, conversationId={}",
                    command.getPayoutId(), responseCode, conversationId);
        } else {
            log.warn("[Daraja][Reply] Daraja refused the request; nothing was sent. payoutId={}, responseCode={}, "
                    + "description={}", command.getPayoutId(), responseCode, description);
        }
    }

    private ProviderDispatchResult uncertain(PayoutProviderRequest command, DarajaTransportException e) {
        log.warn("[Daraja][NoReply] No usable reply from Daraja, so money may have moved; payout will be "
                + "UNKNOWN and not resent. payoutId={}, failure={}",
                command.getPayoutId(), FailureSummary.of(e));
        return new UncertainPayout("provider transport outcome unknown");
    }

    private ProviderDispatchResult classifyAcknowledgement(DarajaB2cAck acknowledgement) {
        if (acknowledgement == null) return new UncertainPayout("empty provider acknowledgement");
        if (!hasResponseCode(acknowledgement)) {
            return new UncertainPayout("provider acknowledgement lacks ResponseCode");
        }
        if (!DarajaConstants.SUCCESS_RESULT_CODE.equals(acknowledgement.getResponseCode())) {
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
        String safeDescription = description == null
                ? null
                : description.substring(0, Math.min(description.length(), 255));
        return new RejectedPayout(acknowledgement.getResponseCode(), safeDescription);
    }

    private boolean hasConversationId(DarajaB2cAck acknowledgement) {
        String conversationId = acknowledgement.getConversationId();
        return conversationId != null && !conversationId.isBlank() && conversationId.length() <= 64;
    }
}
