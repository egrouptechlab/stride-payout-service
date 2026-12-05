package com.stride.payout.provider.imbank.payout;

import lombok.extern.slf4j.Slf4j;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.ProviderValidationException;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.SettledPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import com.stride.shared.util.FailureSummary;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Submits payouts through the I&M Payment Gateway. The request reference is derived from the
 * payout ID, so one payout always carries one reference. Only an explicit failure, or a refusal
 * status without a response code, rejects a payout; every other unclear reply stays uncertain.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ImBankProvider implements PayoutProvider {
    static final String CODE = "IM_KE";
    private static final long MAX_REFERENCE_SEQUENCE = 99_999_999_999L;
    private static final int MAX_RECEIPT_ID = 61;
    private static final Set<Integer> REFUSALS = Set.of(400, 401, 403);

    private final ImBankConfig config;
    private final ImBankPaymentFactory payments;
    private final ImBankGateway gateway;

    @Override
    public String providerCode() {
        return CODE;
    }

    @Override
    public boolean sendingDisabled() {
        return !config.isEnabled();
    }

    @Override
    public Optional<String> generateReference(long payoutId, String sourceIdentifier) {
        long sequence = payoutId + resolveAccount(sourceIdentifier).getReferenceOffset();
        if (sequence <= 0 || sequence > MAX_REFERENCE_SEQUENCE) {
            throw new IllegalStateException("I&M reference sequence is out of range");
        }
        return Optional.of("9" + String.format("%011d", sequence));
    }

    @Override
    public ProviderDispatchResult dispatch(PayoutProviderRequest command) {
        if (!config.isEnabled()) {
            throw new PreDispatchException(new IllegalStateException("I&M payouts are disabled"));
        }
        ImBankAccountSettings account;
        String reference;
        ImBankPayment payment;
        try {
            command.validate();
            account = resolveAccount(command.getSourceIdentifier());
            reference = generateReference(command.getPayoutId(), command.getSourceIdentifier()).orElseThrow();
            payment = payments.create(command, account);
        } catch (IllegalArgumentException invalid) {
            throw new ProviderValidationException(invalid);
        }
        try {
            ImBankReply reply = gateway.pay(account, reference, payment);
            log.info("[ImBank][Reply] I&M answered the payment request. payoutId={}, reference={}, "
                    + "httpStatus={}, responseCode={}",
                    command.getPayoutId(), reference, reply.getStatus(), reply.getResponseCode());
            return classify(reply, reference);
        } catch (ImBankTransportException exception) {
            log.warn("[ImBank][NoReply] No usable reply from I&M, so money may have moved; payout will be "
                    + "UNKNOWN and not resent. I&M has no status query, so confirm by reference. payoutId={}, "
                    + "reference={}, failure={}",
                    command.getPayoutId(), reference, FailureSummary.of(exception));
            return new UncertainPayout("provider transport outcome unknown");
        }
    }

    private ImBankAccountSettings resolveAccount(String sourceIdentifier) {
        ImBankAccountSettings account = config.findByAccountNumber(sourceIdentifier);
        if (account == null) {
            throw new PreDispatchException(new IllegalStateException("no I&M account configured for source"));
        }
        return account;
    }

    private ProviderDispatchResult classify(ImBankReply reply, String reference) {
        if (reply.getStatus() >= 500) return new UncertainPayout("provider server error");
        String code = reply.getResponseCode();
        if (code == null) return classifyMissingCode(reply);
        if ("FAILED".equals(code)) return new RejectedPayout("FAILED", extractDescription(reply));
        if (reply.getStatus() < 300 && "SUCCESS".equals(code)) return classifySettlement(reply);
        if (reply.getStatus() < 300 && "ACCEPTED".equals(code)) return new AcceptedPayout(reference);
        return new UncertainPayout("unrecognised provider reply");
    }

    private ProviderDispatchResult classifyMissingCode(ImBankReply reply) {
        return REFUSALS.contains(reply.getStatus())
                ? new RejectedPayout("HTTP_" + reply.getStatus(), "provider refused the request")
                : new UncertainPayout("provider reply lacks responseCode");
    }

    private ProviderDispatchResult classifySettlement(ImBankReply reply) {
        String id = reply.getTargetTransactionId();
        if (id == null || id.length() > MAX_RECEIPT_ID) {
            return new UncertainPayout("provider success lacks a usable transaction ID");
        }
        return new SettledPayout("IM-" + id);
    }

    private String extractDescription(ImBankReply reply) {
        String message = reply.getResponseMessage();
        return message == null ? null : message.substring(0, Math.min(message.length(), 255));
    }
}
