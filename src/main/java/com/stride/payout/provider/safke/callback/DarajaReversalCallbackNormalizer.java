package com.stride.payout.provider.safke.callback;

import com.stride.payout.provider.safke.DarajaConstants;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/**
 * Converts Safaricom's TransactionReversal result envelope into a provider-independent outcome.
 * Success requires a receipt (read directly from the envelope, never merged from a parameter —
 * reversal callbacks carry no TransactionReceipt) and an Amount parameter.
 */
@Component
public class DarajaReversalCallbackNormalizer {
    public ProviderCallbackResult normalizeResult(DarajaB2cCallback callback) {
        DarajaResult result = requireResult(callback);
        requireCorrelationId(result, "missing ConversationID");
        if (result.getResultCode() == null) {
            throw new IllegalArgumentException("reversal result lacks ResultCode");
        }
        if (DarajaConstants.SUCCESS_RESULT_CODE.equals(result.getResultCode())) {
            return ProviderCallbackResult.builder()
                    .providerCorrelationId(result.getConversationId())
                    .outcome(ProviderCallbackOutcome.SUCCESS)
                    .providerTransactionId(requireReceipt(result))
                    .resultCode(DarajaConstants.SUCCESS_RESULT_CODE)
                    .description(result.getResultDescription())
                    .amount(extractAmount(result))
                    .build();
        }
        return ProviderCallbackResult.builder()
                .providerCorrelationId(result.getConversationId())
                .outcome(ProviderCallbackOutcome.FAILURE)
                .resultCode(result.getResultCode())
                .description(result.getResultDescription())
                .build();
    }

    private BigDecimal extractAmount(DarajaResult result) {
        DarajaResultParameters parameters = result.getResultParameters();
        if (parameters != null && parameters.getParameters() != null) {
            for (DarajaResultParameter parameter : parameters.getParameters()) {
                if (parameter != null && "Amount".equals(parameter.getKey()) && parameter.getValue() != null) {
                    try {
                        return new BigDecimal(parameter.getValue().toString());
                    } catch (NumberFormatException exception) {
                        throw new IllegalArgumentException("invalid Amount", exception);
                    }
                }
            }
        }
        throw new IllegalArgumentException("successful reversal result lacks Amount");
    }

    private DarajaResult requireResult(DarajaB2cCallback callback) {
        if (callback == null || callback.getResult() == null) {
            throw new IllegalArgumentException("missing reversal result");
        }
        return callback.getResult();
    }

    private void requireCorrelationId(DarajaResult result, String message) {
        String correlationId = result.getConversationId();
        if (correlationId == null || correlationId.isBlank() || correlationId.length() > 64) {
            throw new IllegalArgumentException(message);
        }
    }

    private String requireReceipt(DarajaResult result) {
        String receipt = result.getTransactionId();
        if (receipt == null || receipt.isBlank() || receipt.length() > 64) {
            throw new IllegalArgumentException("successful reversal result lacks receipt");
        }
        return receipt;
    }
}
