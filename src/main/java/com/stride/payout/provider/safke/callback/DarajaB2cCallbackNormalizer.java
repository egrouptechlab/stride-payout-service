package com.stride.payout.provider.safke.callback;

import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import java.math.BigDecimal;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Converts Safaricom's result envelope into a provider-independent outcome. Success requires a
 * receipt and ConversationID. Conflicting receipt fields are rejected instead of choosing one. A B2B
 * result (a till or paybill payment) comes to the same ResultURL; it may report its amount as
 * {@code Amount} rather than {@code TransactionAmount}, or, for a till payment, report no amount
 * at all (only account balances) — {@link ProviderCallbackResult#isAmountReported()} is {@code false}
 * then, so persistence settles the payout on the outcome alone instead of verifying an amount that
 * was never sent.
 */
@Component
public class DarajaB2cCallbackNormalizer {
    private static final Set<String> AMOUNT_KEYS = Set.of("TransactionAmount", "Amount");

    public ProviderCallbackResult normalizeResult(DarajaB2cCallback callback) {
        DarajaResult result = requireResult(callback);
        requireCorrelationId(result, "missing ConversationID");
        if (result.getResultCode() == null) {
            throw new IllegalArgumentException("B2C result lacks ResultCode");
        }
        if (DarajaConstants.SUCCESS_RESULT_CODE.equals(result.getResultCode())) {
            BigDecimal amount = extractAmount(result);
            return ProviderCallbackResult.builder()
                    .providerCorrelationId(result.getConversationId())
                    .outcome(ProviderCallbackOutcome.SUCCESS)
                    .providerTransactionId(resolveReceipt(result))
                    .resultCode(DarajaConstants.SUCCESS_RESULT_CODE)
                    .description(result.getResultDescription())
                    .amount(amount)
                    .amountReported(amount != null)
                    .build();
        }
        return ProviderCallbackResult.builder()
                .providerCorrelationId(result.getConversationId())
                .outcome(ProviderCallbackOutcome.FAILURE)
                .resultCode(result.getResultCode())
                .description(result.getResultDescription())
                .build();
    }

    /**
     * {@code null} when the result carries neither key: a B2B till payment's success callback
     * reports only account balances (no amount at all), not just under a different key name.
     */
    private BigDecimal extractAmount(DarajaResult result) {
        DarajaResultParameters parameters = result.getResultParameters();
        if (parameters != null && parameters.getParameters() != null) {
            for (DarajaResultParameter parameter : parameters.getParameters()) {
                if (parameter != null && AMOUNT_KEYS.contains(parameter.getKey())
                        && parameter.getValue() != null) {
                    try {
                        return new BigDecimal(parameter.getValue().toString());
                    } catch (NumberFormatException exception) {
                        throw new IllegalArgumentException("invalid TransactionAmount", exception);
                    }
                }
            }
        }
        return null;
    }

    private DarajaResult requireResult(DarajaB2cCallback callback) {
        if (callback == null || callback.getResult() == null) {
            throw new IllegalArgumentException("missing B2C result");
        }
        return callback.getResult();
    }

    private void requireCorrelationId(DarajaResult result, String message) {
        String correlationId = result.getConversationId();
        if (correlationId == null || correlationId.isBlank() || correlationId.length() > 64) {
            throw new IllegalArgumentException(message);
        }
    }

    private String resolveReceipt(DarajaResult result) {
        String receipt = result.getTransactionId();
        DarajaResultParameters parameters = result.getResultParameters();
        if (parameters != null && parameters.getParameters() != null) {
            for (DarajaResultParameter parameter : parameters.getParameters()) {
                receipt = mergeReceipt(receipt, parameter);
            }
        }
        if (receipt == null || receipt.isBlank() || receipt.length() > 64) {
            throw new IllegalArgumentException("successful B2C result lacks receipt");
        }
        return receipt;
    }

    private String mergeReceipt(String current, DarajaResultParameter parameter) {
        if (parameter == null || !"TransactionReceipt".equals(parameter.getKey())
                || parameter.getValue() == null)
            return current;
        String candidate = parameter.getValue().toString();
        if (current != null && !current.equals(candidate)) {
            throw new IllegalArgumentException("conflicting B2C receipts");
        }
        return candidate;
    }
}
