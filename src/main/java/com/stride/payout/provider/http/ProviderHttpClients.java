package com.stride.payout.provider.http;

import com.stride.shared.http.HttpPayloadLoggingInterceptor;
import java.time.Duration;
import java.util.Map;
import lombok.experimental.UtilityClass;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.web.client.RestClient;

/**
 * Builds the HTTP client a provider gateway uses, with one timeout for connecting and reading,
 * and {@link HttpPayloadLoggingInterceptor} attached so every outbound call is logged.
 */
@UtilityClass
public class ProviderHttpClients {
    public RestClient create(String baseUrl, Duration timeout, String client, String oauthPath,
            String defaultOperation, Map<String, String> operationsByPath) {
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
                        ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(timeout)
                                .withReadTimeout(timeout)))
                .requestInterceptor(new HttpPayloadLoggingInterceptor(client, oauthPath, defaultOperation,
                        operationsByPath))
                .build();
    }
}
