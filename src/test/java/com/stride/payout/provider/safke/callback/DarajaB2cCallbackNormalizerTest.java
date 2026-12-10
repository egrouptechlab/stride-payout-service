package com.stride.payout.provider.safke.callback;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DarajaB2cCallbackNormalizerTest {
    private final DarajaB2cCallbackNormalizer normalizer = new DarajaB2cCallbackNormalizer();

    @Test
    void readsASuccessfulB2bResultWhoseAmountIsReportedAsAmount() throws Exception {
        String body = """
                {"Result":{"ResultType":"0","ResultCode":"0","ResultDesc":"The service request is processed successfully",
                 "OriginatorConversationID":"o-1","ConversationID":"AG_2","TransactionID":"QKA81LK5CY",
                 "ResultParameters":{"ResultParameter":[
                   {"Key":"DebitAccountBalance","Value":"{Amount={CurrencyCode=KES, MinimumAmount=618683}}"},
                   {"Key":"Amount","Value":"1500.00"},
                   {"Key":"ReceiverPartyPublicName","Value":"888880 - Acme Utilities"}]}}}
                """;

        ProviderCallbackResult result = normalizer.normalizeResult(
                new ObjectMapper().readValue(body, DarajaB2cCallback.class));

        assertThat(result.getOutcome()).isEqualTo(ProviderCallbackOutcome.SUCCESS);
        assertThat(result.getProviderCorrelationId()).isEqualTo("AG_2");
        assertThat(result.getProviderTransactionId()).isEqualTo("QKA81LK5CY");
        assertThat(result.getAmount()).isEqualByComparingTo(new BigDecimal("1500"));
    }

    @Test
    void readsASuccessfulB2bTillResultThatReportsNoAmountAtAll() throws Exception {
        String body = """
                {"Result":{"ResultType":0,"ResultCode":0,"ResultDesc":"The service request is processed successfully.",
                 "OriginatorConversationID":"o-1","ConversationID":"AG_3","TransactionID":"ULAUH9WB5G",
                 "ResultParameters":{"ResultParameter":[
                   {"Key":"Currency","Value":"KES"},
                   {"Key":"DebitAccountCurrentBalance","Value":"{Amount={CurrencyCode=KES, MinimumAmount=373700, BasicAmount=3737.00}}"},
                   {"Key":"InitiatorAccountCurrentBalance","Value":"{Amount={CurrencyCode=KES, MinimumAmount=373700, BasicAmount=3737.00}}"}]}}}
                """;

        ProviderCallbackResult result = normalizer.normalizeResult(
                new ObjectMapper().readValue(body, DarajaB2cCallback.class));

        assertThat(result.getOutcome()).isEqualTo(ProviderCallbackOutcome.SUCCESS);
        assertThat(result.getProviderCorrelationId()).isEqualTo("AG_3");
        assertThat(result.getProviderTransactionId()).isEqualTo("ULAUH9WB5G");
        assertThat(result.getAmount()).isNull();
        assertThat(result.isAmountReported()).isFalse();
    }
}
