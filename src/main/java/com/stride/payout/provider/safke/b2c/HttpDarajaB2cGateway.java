package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import com.stride.payout.provider.spi.PreDispatchException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Calls Daraja OAuth and B2C using credentials configured for the source shortcode. OAuth failure
 * happens before payout submission and can be retried; a B2C transport failure may have occurred
 * after Safaricom received the request and is reported as uncertain to the provider adapter.
 * Access tokens remain in memory until shortly before expiry.
 */
final class HttpDarajaB2cGateway implements DarajaB2cGateway {
    private final DarajaB2cConfig properties;
    private final Clock clock;
    private final RestClient http;
    private final Map<String, DarajaCachedToken> tokens = new HashMap<>();

    HttpDarajaB2cGateway(DarajaB2cConfig properties, Clock clock) {
        this(properties, clock, RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
                        ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(Duration.ofMillis(properties.getTimeoutMs()))
                                .withReadTimeout(Duration.ofMillis(properties.getTimeoutMs()))))
                .build());
    }

    HttpDarajaB2cGateway(DarajaB2cConfig properties, Clock clock, RestClient http) {
        this.properties = properties;
        this.clock = clock;
        this.http = http;
    }

    @Override
    public DarajaB2cAck submit(DarajaB2cRequest request, DarajaB2cAccount account) {
        var configured = properties.findByShortcode(account.getShortcode());
        if (configured == null) throw new IllegalArgumentException("no Daraja account configured for source");
        validateConnectionSettings(configured);
        String accessToken = token(account.getShortcode(), configured);
        return submitRequest(request, accessToken);
    }

    private void validateConnectionSettings(DarajaB2cAccountSettings account) {
        if (blank(properties.getBaseUrl()) || blank(properties.getOauthPath())
                || blank(properties.getB2cPaymentPath()) || blank(account.getConsumerKey())
                || blank(account.getConsumerSecret())) {
            throw new PreDispatchException(new IllegalStateException("Daraja configuration incomplete"));
        }
    }

    private DarajaB2cAck submitRequest(DarajaB2cRequest request, String accessToken) {
        try {
            return http.post().uri(properties.getB2cPaymentPath())
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(request)
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (r, response) -> {
                        throw new HttpClientErrorException(response.getStatusCode());
                    })
                    .body(DarajaB2cAck.class);
        } catch (HttpClientErrorException e) {
            return new DarajaB2cAck("HTTP_" + e.getStatusCode().value(), "provider rejected request", null, null);
        } catch (RestClientException e) {
            throw new DarajaTransportException(e);
        }
    }

    private synchronized String token(String source, DarajaB2cAccountSettings account) {
        DarajaCachedToken cached = tokens.get(source);
        Instant now = clock.instant();
        if (cached != null && cached.getExpiresAt().isAfter(now.plusSeconds(60))) return cached.getValue();

        DarajaOAuthResponse response = requestOAuthToken(account);
        DarajaCachedToken token = requireToken(response, now);
        tokens.put(source, token);
        return token.getValue();
    }

    private DarajaOAuthResponse requestOAuthToken(DarajaB2cAccountSettings account) {
        String credentials = account.getConsumerKey() + ":" + account.getConsumerSecret();
        String basic = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        try {
            return http.get().uri(properties.getOauthPath())
                    .headers(headers -> headers.setBasicAuth(basic))
                    .retrieve().body(DarajaOAuthResponse.class);
        } catch (RestClientException e) {
            throw new PreDispatchException(e);
        }
    }

    private DarajaCachedToken requireToken(DarajaOAuthResponse response, Instant now) {
        if (response == null || response.getAccessToken() == null || response.getAccessToken().isBlank()) {
            throw new PreDispatchException(new IllegalStateException("Daraja OAuth response lacks access token"));
        }
        try {
            return new DarajaCachedToken(response.getAccessToken(),
                    now.plusSeconds(Long.parseLong(response.getExpiresIn())));
        } catch (NumberFormatException e) {
            throw new PreDispatchException(e);
        }
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
