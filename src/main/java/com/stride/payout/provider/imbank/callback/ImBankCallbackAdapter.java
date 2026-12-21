package com.stride.payout.provider.imbank.callback;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Translates an I&M callback into the shared result. It never rejects a body: anything that is not
 * a final status for a known reference becomes UNKNOWN, which is stored and changes nothing.
 */
@Component
@RequiredArgsConstructor
public class ImBankCallbackAdapter {
    private static final int MAX_REFERENCE = 64;
    private static final int MAX_RECEIPT_ID = 61;
    private static final int MAX_CODE = 40;
    private static final int MAX_NAME = 120;
    private final ObjectMapper json;

    public ProviderCallbackResult normalizeResult(String body) {
        JsonNode callback = parse(body);
        String reference = extractText(callback, "bankReferenceId", MAX_REFERENCE);
        String status = extractText(callback, "bankStatus", MAX_CODE);
        if (reference == null || status == null) {
            return buildOutcome(ProviderCallbackOutcome.UNKNOWN).build();
        }
        JsonNode additions = callback.path("additions");
        String normalized = status.toUpperCase(Locale.ROOT);
        String transactionId = extractText(additions, "transactionID", MAX_RECEIPT_ID);
        if ("PROCESSED".equals(normalized) && transactionId != null) {
            return buildOutcome(ProviderCallbackOutcome.SUCCESS)
                    .providerCorrelationId(reference)
                    .providerTransactionId("IM-" + transactionId)
                    .resultCode(normalized)
                    .beneficiaryName(extractBeneficiaryName(additions))
                    .build();
        }
        ProviderCallbackOutcome outcome = "FAILED".equals(normalized)
                ? ProviderCallbackOutcome.FAILURE
                : ProviderCallbackOutcome.UNKNOWN;
        return buildOutcome(outcome).providerCorrelationId(reference).resultCode(normalized).build();
    }

    /** I&M callbacks never state an amount. */
    private ProviderCallbackResult.ProviderCallbackResultBuilder buildOutcome(ProviderCallbackOutcome outcome) {
        return ProviderCallbackResult.builder().outcome(outcome).amountReported(false);
    }

    private JsonNode parse(String body) {
        try {
            JsonNode node = json.readTree(body);
            return node == null ? json.createObjectNode() : node;
        } catch (JsonProcessingException exception) {
            return json.createObjectNode();
        }
    }

    /** Returns null for a missing, blank, or oversized value instead of truncating identifiers. */
    private String extractText(JsonNode node, String field, int maxLength) {
        String value = node.path(field).asText("");
        return value.isBlank() || value.length() > maxLength ? null : value;
    }

    private String extractBeneficiaryName(JsonNode additions) {
        String value = additions.path("beneficiaryName").asText("");
        return value.isBlank() ? null : value.substring(0, Math.min(value.length(), MAX_NAME));
    }
}
