package com.stride.payout.provider.safke.b2c;

import com.stride.payout.provider.http.AccessToken;
import com.stride.payout.provider.http.AccessTokenCache;
import com.stride.payout.provider.http.ProviderHttpClients;
import com.stride.payout.provider.http.ProviderOutboundCallRecorder;
import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import com.stride.payout.provider.spi.PreDispatchException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Calls Daraja OAuth and B2C or B2B using credentials configured for the source shortcode. OAuth failure
 * happens before payout submission and can be retried; a B2C transport failure may have occurred
 * after Safaricom received the request and is reported as uncertain to the provider adapter.
 * Access tokens are cached until shortly before expiry and dropped when a submission returns 401.
 */
final class HttpDarajaB2cGateway implements DarajaB2cGateway {
    private final DarajaB2cConfig properties;
    private final RestClient http;
    private final AccessTokenCache tokens;

    HttpDarajaB2cGateway(DarajaB2cConfig properties, Clock clock, ProviderOutboundCallRecorder recorder) {
        this(properties, clock, ProviderHttpClients.create(properties.getBaseUrl(),
                Duration.ofMillis(properties.getTimeoutMs()), "daraja-b2c", properties.getOauthPath(),
                "Daraja B2C call", Map.of(properties.getB2cPaymentPath(), "Daraja B2C payment",
                        properties.getB2bPaymentPath(), "Daraja B2B payment"),
                recorder));
    }

    HttpDarajaB2cGateway(DarajaB2cConfig properties, Clock clock, RestClient http) {
        this.properties = properties;
        this.tokens = new AccessTokenCache(clock);
        this.http = http;
    }

    @Override
    public DarajaB2cAck submit(DarajaB2cRequest request, DarajaB2cAccount account) {
        return submit(properties.getB2cPaymentPath(), request, account);
    }

    @Override
    public DarajaB2cAck submitB2b(DarajaB2bRequest request, DarajaB2cAccount account) {
        return submit(properties.getB2bPaymentPath(), request, account);
    }

    private DarajaB2cAck submit(String path, Object request, DarajaB2cAccount account) {
        var configured = properties.findByShortcode(account.getShortcode());
        if (configured == null) {
            throw new PreDispatchException(new IllegalStateException("no Daraja account configured for source"));
        }
        validateConnectionSettings(configured);
        String accessToken = tokens.getAccessToken(account.getShortcode(), () -> requestToken(configured));
        return submitRequest(path, request, account.getShortcode(), accessToken);
    }

    private void validateConnectionSettings(DarajaB2cAccountSettings account) {
        if (isBlank(properties.getBaseUrl()) || isBlank(properties.getOauthPath())
                || isBlank(properties.getB2cPaymentPath()) || isBlank(properties.getB2bPaymentPath())
                || isBlank(account.getConsumerKey())
                || isBlank(account.getConsumerSecret())) {
            throw new PreDispatchException(new IllegalStateException("Daraja configuration incomplete"));
        }
    }

    private DarajaB2cAck submitRequest(String path, Object request, String shortcode, String accessToken) {
        try {
            return http.post().uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(request)
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (r, response) -> {
                        throw new HttpClientErrorException(response.getStatusCode());
                    })
                    .body(DarajaB2cAck.class);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 401) tokens.evict(shortcode);
            return DarajaB2cAck.builder()
                    .responseCode("HTTP_" + e.getStatusCode().value())
                    .responseDescription("provider rejected request")
                    .build();
        } catch (RestClientException e) {
            throw new DarajaTransportException(e);
        }
    }

    private AccessToken requestToken(DarajaB2cAccountSettings account) {
        String credentials = account.getConsumerKey() + ":" + account.getConsumerSecret();
        String basic = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        DarajaOAuthResponse response = http.get().uri(properties.getOauthPath())
                .headers(headers -> headers.setBasicAuth(basic))
                .retrieve().body(DarajaOAuthResponse.class);
        if (response == null) throw new IllegalStateException("Daraja OAuth response is empty");
        return new AccessToken(response.getAccessToken(),
                Duration.ofSeconds(Long.parseLong(response.getExpiresIn())));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
