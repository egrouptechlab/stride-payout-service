package com.stride.payout.provider.safke.callback;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Parses ResultURL JSON and delegates provider field interpretation to the reversal normalizer.
 * Invalid JSON is a client error; a valid but incomplete result is rejected before it can be
 * acknowledged.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DarajaReversalCallbackAdapter {
    private final ObjectMapper json;
    private final DarajaReversalCallbackNormalizer normalizer;

    /**
     * Parses a ResultURL body and returns the correlation, outcome, receipt, and amount needed for
     * durable matching. Malformed JSON or incomplete settlement evidence is rejected.
     */
    public ProviderCallbackResult normalizeResult(String body) {
        return normalizer.normalizeResult(parse(body));
    }

    private DarajaB2cCallback parse(String body) {
        try {
            return json.readValue(body, DarajaB2cCallback.class);
        } catch (JsonProcessingException exception) {
            log.warn("[DarajaReversalCallback][InvalidJson] Callback body is not valid Daraja result JSON; "
                    + "rejected with 400 and no payout updated.");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid callback body", exception);
        }
    }
}
