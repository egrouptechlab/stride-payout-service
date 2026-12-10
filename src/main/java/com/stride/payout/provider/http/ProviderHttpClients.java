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
 * and {@link HttpPayloadLoggingInterceptor} and {@link ProviderTrafficCaptureInterceptor} attached
 * so every outbound call is both logged and captured raw.
 */
@UtilityClass
public class ProviderHttpClients {
    public RestClient create(String baseUrl, Duration timeout, String client, String oauthPath,
            String defaultOperation, Map<String, String> operationsByPath, ProviderOutboundCallRecorder recorder) {
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
                        ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(timeout)
                                .withReadTimeout(timeout)))
                .requestInterceptor(new HttpPayloadLoggingInterceptor(client, oauthPath, defaultOperation,
                        operationsByPath))
                .requestInterceptor(new ProviderTrafficCaptureInterceptor(client, oauthPath, defaultOperation,
                        operationsByPath, recorder))
                .build();
    }
}
