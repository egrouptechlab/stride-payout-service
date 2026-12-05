package com.stride.shared.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class HttpPayloadSanitizerTest {
    private String summarize(String json) {
        return HttpPayloadSanitizer.summarize(json.getBytes(StandardCharsets.UTF_8), "application/json");
    }

    @Test
    void reversalCallbackPartyNamesAreRedactedLikeTheB2cReceiverName() {
        String body = """
                {"Result":{"ResultParameters":{"ResultParameter":[
                {"Key":"CreditPartyPublicName","Value":"254712345678 - JOHN DOE"},
                {"Key":"DebitPartyPublicName","Value":"600000 - MERCHANT LTD"}]}}}
                """;

        String summarized = summarize(body);

        assertThat(summarized).doesNotContain("JOHN DOE").doesNotContain("254712345678");
        assertThat(summarized).doesNotContain("MERCHANT LTD");
    }

    @Test
    void outboundReversalInitiatorIsRedactedLikeInitiatorName() {
        String body = "{\"Initiator\":\"apisystem\",\"SecurityCredential\":\"xyz\"}";

        String summarized = summarize(body);

        assertThat(summarized).doesNotContain("apisystem");
    }
}
