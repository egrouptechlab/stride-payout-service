package com.stride.shared.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class HttpPayloadSanitizerTest {
    private String summarize(String body) {
        return HttpPayloadSanitizer.summarize(body.getBytes(StandardCharsets.UTF_8), "application/json");
    }

    @Nested
    @DisplayName("Secrets are redacted at any depth and phone numbers masked; hashed or short phone values are redacted whole, and other values pass unchanged")
    class Redaction {
        @Test
        void redactsSecretsAndMasksPhoneNumbers() {
            String body = """
                    {"Amount":123,"Password":"private-password","PhoneNumber":"254712345678",
                     "message":"amount is outside the service's allowed range.",
                     "callbackMetadata":{"Item":[
                       {"Name":"Amount","Value":123},
                       {"Name":"MpesaReceiptNumber","Value":"ABC123XYZ"}]},
                     "credentials":{"consumerKey":"secret-consumer-key-value",
                       "consumerSecret":"secret-consumer-secret-value","passkey":"secret-passkey-value"},
                     "accessToken":"secret-access-token-value","Authorization":"Bearer secret-bearer-value"}
                    """;
            assertThat(summarize(body))
                    .contains("\"Amount\":123", "\"PhoneNumber\":\"254712***678\"",
                            "\"message\":\"amount is outside the service's allowed range.\"", "ABC123XYZ")
                    .doesNotContain("254712345678", "private-password", "secret-consumer-key-value", "secret-consumer-secret-value",
                            "secret-passkey-value", "secret-access-token-value", "secret-bearer-value");
        }

        @Test
        void redactsSensitiveFieldsAtAnyNestingDepth() {
            assertThat(summarize("""
                    {"outer":{"inner":{"password":"deep-secret","amount":50}}}
                    """)).contains("\"amount\":50").doesNotContain("deep-secret");
        }

        @Test
        void passesNonSensitiveValuesThroughUnchanged() {
            // PartyA is payout's B2C shortcode, not a phone number (the mirror image of
            // collection's STK, where PartyA is the payer and PartyB is the shortcode).
            assertThat(summarize("""
                    {"transTime":"20261121054500","reference_code":"712345678","BillRefNumber":"254712345678",
                     "PartyA":"600123","status":"ALLOCATED","id":42,"items":[1,2,3]}
                    """)).contains("\"transTime\":\"20261121054500\"", "\"reference_code\":\"712345678\"",
                            "\"BillRefNumber\":\"254712345678\"", "\"PartyA\":\"600123\"",
                            "\"status\":\"ALLOCATED\"", "\"id\":42", "[1,2,3]");
        }

        @Test
        void redactsHashedOrShortPhoneValuesWholeAndKeepsEmptyAndNull() {
            // A hashed MSISDN is reversible by brute force over the small Kenyan number space.
            assertThat(summarize("""
                    {"MSISDN":"2b8c3e1f9a7d6c5b4a39281706f5e4d3c2b1a0f9e8d7c6b5a4938271605f4e3d",
                     "msisdn":"12345","phone":"","PhoneNumber":null}
                    """)).contains("\"MSISDN\":\"[redacted]\"", "\"msisdn\":\"*****\"", "\"phone\":\"\"",
                            "\"PhoneNumber\":null")
                    .doesNotContain("2b8c3e1f");
        }
    }

    @Nested
    @DisplayName("A phone number is masked in the three digits before its last three, without a leading plus, including in Daraja callback metadata")
    class PhoneMasking {
        @Test
        void masksAStandalonePhoneNumberForALogLine() {
            assertThat(HttpPayloadSanitizer.maskPhoneNumber("254712345678")).isEqualTo("254712***678");
            assertThat(HttpPayloadSanitizer.maskPhoneNumber("+254712345678")).isEqualTo("254712***678");
            assertThat(HttpPayloadSanitizer.maskPhoneNumber("0712 345 678")).isEqualTo("[redacted]");
            assertThat(HttpPayloadSanitizer.maskPhoneNumber("12345")).isEqualTo("*****");
            assertThat(HttpPayloadSanitizer.maskPhoneNumber(null)).isNull();
        }

        @Test
        void masksTheThreeDigitsBeforeTheLastThreeAndDropsALeadingPlus() {
            // PartyB is payout's B2C recipient phone number, not the shortcode.
            assertThat(summarize("""
                    {"msisdn":"254712345678","MSISDN":"0712345678","payer_msisdn":"+254712345678",
                     "phone_number":"254700111222","PartyB":254711222333,
                     "subscriber":{"country":"KE","msisdn":"712345999"}}
                    """)).contains("\"msisdn\":\"254712***678\"", "\"MSISDN\":\"0712***678\"",
                            "\"payer_msisdn\":\"254712***678\"", "\"phone_number\":\"254700***222\"",
                            "\"PartyB\":\"254711***333\"", "\"msisdn\":\"712***999\"", "\"country\":\"KE\"")
                    .doesNotContain("+254", "254712345678", "0712345678", "254700111222", "254711222333", "712345999");
        }

        @Test
        void masksPhoneNumberInSafaricomCallbackMetadataItems() {
            assertThat(summarize("""
                    {"Body":{"stkCallback":{"CallbackMetadata":{"Item":[
                      {"Name":"Amount","Value":100},
                      {"Name":"MpesaReceiptNumber","Value":"NLJ7RT61SV"},
                      {"Name":"PhoneNumber","Value":254708374149}]}}}}
                    """)).contains("{\"Name\":\"Amount\",\"Value\":100}", "NLJ7RT61SV",
                            "{\"Name\":\"PhoneNumber\",\"Value\":\"254708***149\"}")
                    .doesNotContain("254708374149");
        }
    }

    @Nested
    @DisplayName("Malformed, non-JSON or oversized bodies are omitted at the exact byte limit, and identifiers with control characters or excess length are redacted")
    class Limits {
        @Test
        void omitsMalformedNonJsonAndOversizedBodies() {
            assertThat(summarize("{private-secret")).isEqualTo("[invalid-json-body]");
            assertThat(summarize("   ")).isEqualTo("[empty-json-body]");
            assertThat(HttpPayloadSanitizer.summarize("not-json".getBytes(StandardCharsets.UTF_8), "text/plain"))
                    .isEqualTo("[non-json-body]");
            assertThat(summarize("x".repeat(HttpPayloadSanitizer.MAX_BODY_BYTES + 1)))
                    .isEqualTo("[body-over-limit]");
        }

        @Test
        void enforcesTheExactByteLimit() {
            String json = "{\"amount\":10}";
            String atLimit = json + " ".repeat(HttpPayloadSanitizer.MAX_BODY_BYTES - json.length());
            assertThat(summarize(atLimit)).isEqualTo(json);
            assertThat(summarize(atLimit + " ")).isEqualTo("[body-over-limit]");
        }

        @Test
        void safeIdentifierAllowsOrdinaryValuesAndRedactsControlCharactersOrOversizedInput() {
            assertThat(HttpPayloadSanitizer.safeIdentifier("ORDER-42")).isEqualTo("ORDER-42");
            assertThat(HttpPayloadSanitizer.safeIdentifier("254712345678")).isEqualTo("254712345678");
            assertThat(HttpPayloadSanitizer.safeIdentifier(null)).isEqualTo("[redacted]");
            assertThat(HttpPayloadSanitizer.safeIdentifier("bad\nlog")).isEqualTo("[redacted]");
            assertThat(HttpPayloadSanitizer.safeIdentifier("x".repeat(101))).isEqualTo("[redacted]");
        }
    }

    @Nested
    @DisplayName("Payout-specific fields: provider result-parameter names, I&M names on both payload directions, and the merchant-facing payout request")
    class PayoutSpecificFields {
        @Test
        void redactsDarajaB2cResultParameterNamesEvenWhenMixedWithAPhoneNumber() {
            assertThat(summarize("""
                    {"ResultParameters":{"ResultParameter":[
                      {"Key":"TransactionAmount","Value":10},
                      {"Key":"TransactionReceipt","Value":"SG632NMUAB"},
                      {"Key":"ReceiverPartyPublicName","Value":"254705912645 - NICHOLAS JOHN SONGOK"}]}}
                    """))
                    .contains("\"Key\":\"TransactionAmount\"", "\"Value\":10",
                            "\"Key\":\"TransactionReceipt\"", "\"Value\":\"SG632NMUAB\"",
                            "\"Key\":\"ReceiverPartyPublicName\"", "\"Value\":\"[redacted]\"")
                    .doesNotContain("254705912645", "NICHOLAS JOHN SONGOK");
        }

        @Test
        void redactsImBankNameFieldsOnBothCallbackAndOutboundShapes() {
            assertThat(summarize("""
                    {"additions":{"transactionID":"X1","beneficiaryName":"JANE DOE"}}
                    """)).doesNotContain("JANE DOE");
            assertThat(summarize("""
                    {"receiver":{"receiverAccountNo":"1234567890123","receiverAccountFullName":"JANE DOE"},
                     "sender":{"senderAccountNo":"9876543210987","senderName":"ACME LTD"}}
                    """))
                    .contains("\"receiverAccountNo\":\"1234567***123\"", "\"senderAccountNo\":\"9876543***987\"")
                    .doesNotContain("JANE DOE", "ACME LTD", "1234567890123", "9876543210987");
        }

        @Test
        void masksTheMerchantFacingPayoutRequestBodyRegardlessOfDestinationMethodButKeepsTheRecipientName() {
            assertThat(summarize("""
                    {"method":"mpesa","recipientIdentifier":"254712345678","recipientName":"JOHN DOE","amount":500}
                    """))
                    .contains("\"recipientIdentifier\":\"254712***678\"", "\"recipientName\":\"JOHN DOE\"",
                            "\"amount\":500")
                    .doesNotContain("254712345678");
            assertThat(summarize("""
                    {"method":"im_account","phone":"7612345","recipientName":"JANE SMITH"}
                    """)).contains("JANE SMITH").doesNotContain("7612345");
        }

        @Test
        void redactsDarajaB2cSecurityCredentialAndInitiatorName() {
            assertThat(summarize("""
                    {"InitiatorName":"apisystem","SecurityCredential":"base64-encrypted-value","Amount":100}
                    """))
                    .contains("\"Amount\":100")
                    .doesNotContain("apisystem", "base64-encrypted-value");
        }

        @Test
        void leavesTheShortcodeAndNonSensitiveResultParameterPairsUnredacted() {
            assertThat(summarize("""
                    {"PartyA":"600123","ResultParameters":{"ResultParameter":[
                      {"Key":"B2CRecipientIsRegisteredCustomer","Value":"Y"}]}}
                    """)).contains("\"PartyA\":\"600123\"", "\"Value\":\"Y\"");
        }
    }
}
