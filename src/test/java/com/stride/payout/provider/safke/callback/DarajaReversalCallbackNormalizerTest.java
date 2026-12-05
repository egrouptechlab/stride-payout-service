package com.stride.payout.provider.safke.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import java.util.List;
import org.junit.jupiter.api.Test;

class DarajaReversalCallbackNormalizerTest {
    private final DarajaReversalCallbackNormalizer normalizer = new DarajaReversalCallbackNormalizer();

    private DarajaB2cCallback callbackWithResultParameter(String key, String value) {
        DarajaResultParameter parameter = new DarajaResultParameter();
        parameter.setKey(key);
        parameter.setValue(value);
        DarajaResultParameters parameters = new DarajaResultParameters();
        parameters.setParameters(List.of(parameter));

        DarajaResult result = new DarajaResult();
        result.setResultCode("0");
        result.setConversationId("AG_1");
        result.setResultParameters(parameters);

        DarajaB2cCallback callback = new DarajaB2cCallback();
        callback.setResult(result);
        return callback;
    }

    private DarajaB2cCallback callbackWithNoResultParameters() {
        DarajaResult result = new DarajaResult();
        result.setResultCode("0");
        result.setConversationId("AG_1");
        result.setTransactionId("SKE52PAWR9");

        DarajaB2cCallback callback = new DarajaB2cCallback();
        callback.setResult(result);
        return callback;
    }

    @Test
    void successfulReversalReadsAmountFromTheAmountParameterAndReceiptFromTheEnvelope() {
        DarajaB2cCallback callback = callbackWithResultParameter("Amount", "1.00");
        callback.getResult().setTransactionId("SKE52PAWR9");

        ProviderCallbackResult result = normalizer.normalizeResult(callback);

        assertThat(result.getOutcome()).isEqualTo(ProviderCallbackOutcome.SUCCESS);
        assertThat(result.getProviderTransactionId()).isEqualTo("SKE52PAWR9");
        assertThat(result.getAmount()).isEqualByComparingTo("1.00");
    }

    @Test
    void successfulReversalWithNoAmountParameterIsRejected() {
        DarajaB2cCallback callback = callbackWithNoResultParameters();

        assertThatThrownBy(() -> normalizer.normalizeResult(callback))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAlphanumericReversalRejectionCodeClassifiesAsAFailureInsteadOfFailingToParse() {
        DarajaResult result = new DarajaResult();
        result.setResultCode("R000001");
        result.setResultDescription("The transaction has already been reversed");
        result.setConversationId("AG_1");
        DarajaB2cCallback callback = new DarajaB2cCallback();
        callback.setResult(result);

        ProviderCallbackResult normalized = normalizer.normalizeResult(callback);

        assertThat(normalized.getOutcome()).isEqualTo(ProviderCallbackOutcome.FAILURE);
        assertThat(normalized.getResultCode()).isEqualTo("R000001");
    }
}
