package com.stride.payout.provider.imbank.payout;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.http.AccessToken;
import com.stride.payout.provider.http.AccessTokenCache;
import com.stride.payout.provider.http.ProviderHttpClients;
import com.stride.payout.provider.http.ProviderOutboundCallRecorder;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.PreDispatchException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;

/**
 * Calls the I&M token and MakePayment APIs. Token and checksum failures happen before submission
 * and can be retried; once MakePayment is attempted, a missing or unreadable reply is reported as
 * a transport failure because the bank may have processed it.
 */
class HttpImBankGateway implements ImBankGateway {
    private static final int DEFAULT_TOKEN_SECONDS = 3600;
    private final ImBankConfig config;
    private final ObjectMapper json;
    private final RestClient tokenHttp;
    private final RestClient paymentHttp;
    private final AccessTokenCache tokens;

    HttpImBankGateway(ImBankConfig config, ObjectMapper json, Clock clock, ProviderOutboundCallRecorder recorder) {
        this(config, json, clock,
                // The token client is dedicated entirely to credential exchange, with no other path to
                // single out, so capture is disabled for it outright (null recorder) rather than raw
                // credentials ending up in provider_outbound_call.
                ProviderHttpClients.create(config.getBaseUrl(), Duration.ofMillis(config.getTokenTimeoutMs()),
                        "imbank", null, "I&M OAuth token", Map.of(), null),
                ProviderHttpClients.create(config.getBaseUrl(), Duration.ofMillis(config.getPaymentTimeoutMs()),
                        "imbank", null, "I&M MakePayment", Map.of(), recorder));
    }

    HttpImBankGateway(ImBankConfig config, ObjectMapper json, Clock clock, RestClient tokenHttp,
                      RestClient paymentHttp) {
        this.config = config;
        this.json = json;
        this.tokens = new AccessTokenCache(clock);
        this.tokenHttp = tokenHttp;
        this.paymentHttp = paymentHttp;
    }

    @Override
    public ImBankReply pay(ImBankAccountSettings account, String reference, ImBankPayment payment) {
        String token = tokens.getAccessToken(account.getAccountNumber(), () -> requestToken(account));
        return send(account, reference, payment, token, calculateChecksum(account, reference, payment));
    }

    /** Computed before submission, so a bad key leaves the payout unsent. */
    private String calculateChecksum(ImBankAccountSettings account, String reference, ImBankPayment payment) {
        try {
            return ImBankChecksum.of(account.getPublicKey(), payment.getServiceName(), account.getChannelId(),
                    reference, account.getAccountNumber(), payment.getAmount(), "KES");
        } catch (RuntimeException unsent) {
            throw new PreDispatchException(unsent);
        }
    }

    private ImBankReply send(ImBankAccountSettings account, String reference, ImBankPayment payment,
                             String token, String checksum) {
        try {
            return paymentHttp.post().uri(config.getPaymentPath())
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        headers.setBearerAuth(token);
                        headers.set("serviceName", payment.getServiceName());
                        headers.set("initChannelID", account.getChannelId());
                        headers.set("requestRefNum", reference);
                        headers.set("countryCode", "KE");
                        headers.set("checkSum", checksum);
                    })
                    .body(payment.getBody())
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        // Dropped before parsing: a 401 body may not be JSON.
                        if (status == 401) tokens.evict(account.getAccountNumber());
                        return parseReply(status, StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8));
                    });
        } catch (RuntimeException unknown) {
            throw new ImBankTransportException(unknown);
        }
    }

    private ImBankReply parseReply(int status, String body) {
        JsonNode node = parse(body);
        return new ImBankReply(status, extractText(node, "responseCode"), extractText(node, "responseMessage"),
                extractText(node, "targetTranID"));
    }

    private AccessToken requestToken(ImBankAccountSettings account) {
        JsonNode node = tokenHttp.post().uri(config.getTokenPath())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .headers(headers -> headers.setBasicAuth(account.getConsumerKey(), account.getConsumerSecret()))
                .body("grant_type=client_credentials")
                .retrieve()
                .body(JsonNode.class);
        long seconds = node == null ? 0 : node.path("expires_in").asLong(DEFAULT_TOKEN_SECONDS);
        return new AccessToken(extractText(node, "access_token"), Duration.ofSeconds(seconds));
    }

    private JsonNode parse(String body) {
        try {
            JsonNode node = json.readTree(body);
            if (node == null || !node.isObject()) throw new IllegalStateException("I&M reply is not a JSON object");
            return node;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("I&M reply is not JSON", exception);
        }
    }

    private String extractText(JsonNode node, String field) {
        String value = node == null ? "" : node.path(field).asText("");
        return value.isBlank() ? null : value;
    }
}
