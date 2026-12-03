package com.stride.payout.provider.safke.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DarajaB2cCallbackAdapterTest {
    private final DarajaB2cCallbackAdapter adapter = new DarajaB2cCallbackAdapter(
            new ObjectMapper(), new DarajaB2cCallbackNormalizer());

    @Nested
    @DisplayName("Safaricom's success and failure results map to an outcome with the conversation ID, receipt and amount")
    class Results {
        @Test
        void resultMapsSuppliedSuccessPayload() {
            String body = """
                    {"Result":{"ResultType":0,"ResultCode":0,
                    "ResultDesc":"The service request is processed successfully.",
                    "OriginatorConversationID":"53e3-4aa8-9fe0-8fb5e4092cdd3533373",
                    "ConversationID":"AG_20240706_2010364430d9bbdaf872",
                    "TransactionID":"SG632NMUAB",
                    "ResultParameters":{"ResultParameter":[
                    {"Key":"TransactionAmount","Value":10},
                    {"Key":"TransactionReceipt","Value":"SG632NMUAB"},
                    {"Key":"ReceiverPartyPublicName","Value":"254705912645 - NICHOLAS JOHN SONGOK"},
                    {"Key":"TransactionCompletedDateTime","Value":"06.07.2024 22:48:52"},
                    {"Key":"B2CUtilityAccountAvailableFunds","Value":8959269.6},
                    {"Key":"B2CWorkingAccountAvailableFunds","Value":1199371.0},
                    {"Key":"B2CRecipientIsRegisteredCustomer","Value":"Y"},
                    {"Key":"B2CChargesPaidAccountAvailableFunds","Value":-1980.0}]},
                    "ReferenceData":{"ReferenceItem":{"Key":"QueueTimeoutURL",
                    "Value":"https://internalsandbox.safaricom.co.ke/mpesa/b2cresults/v1/submit"}}}}
                    """;

            var result = adapter.normalizeResult(body);

            assertThat(result.getOutcome()).isEqualTo(ProviderCallbackOutcome.SUCCESS);
            assertThat(result.getProviderCorrelationId()).isEqualTo("AG_20240706_2010364430d9bbdaf872");
            assertThat(result.getProviderTransactionId()).isEqualTo("SG632NMUAB");
            assertThat(result.getAmount()).isEqualByComparingTo("10.00");
        }

        @Test
        void resultMapsSuppliedFailurePayload() {
            var result = adapter.normalizeResult("""
                    {"Result":{"ResultType":0,"ResultCode":2001,
                    "ResultDesc":"The initiator information is invalid.",
                    "OriginatorConversationID":"53e3-4aa8-9fe0-8fb5e4092cdd3544366",
                    "ConversationID":"AG_20240707_201062f6f6f5804f7a33",
                    "TransactionID":"SG722NMVXQ",
                    "ReferenceData":{"ReferenceItem":{"Key":"QueueTimeoutURL",
                    "Value":"https://internalsandbox.safaricom.co.ke/mpesa/b2cresults/v1/submit"}}}}
                    """);
            assertThat(result.getOutcome()).isEqualTo(ProviderCallbackOutcome.FAILURE);
            assertThat(result.getResultCode()).isEqualTo("2001");
            assertThat(result.getProviderTransactionId()).isNull();
        }
    }

    @Nested
    @DisplayName("A result without a ResultCode or a success without an amount is invalid, and malformed JSON is a 400")
    class InvalidBodies {
        @Test
        void resultCodeIsRequired() {
            String body = "{\"Result\":{\"ConversationID\":\"C1\"}}";
            assertThatThrownBy(() -> adapter.normalizeResult(body)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("ResultCode");
        }

        @Test
        void successRequiresAmount() {
            String body = "{\"Result\":{\"ResultCode\":0,\"ConversationID\":\"C1\",\"TransactionID\":\"R1\"}}";
            assertThatThrownBy(() -> adapter.normalizeResult(body)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("TransactionAmount");
        }

        @Test
        void malformedJsonIsRejected() {
            assertThatThrownBy(() -> adapter.normalizeResult("{invalid"))
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                            .isEqualTo(HttpStatus.BAD_REQUEST));
        }
    }
}
