package com.stride.payout.provider.http;

import java.time.Duration;
import lombok.experimental.UtilityClass;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.web.client.RestClient;

/** Builds the HTTP client a provider gateway uses, with one timeout for connecting and reading. */
@UtilityClass
public class ProviderHttpClients {
    public RestClient create(String baseUrl, Duration timeout) {
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
                        ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(timeout)
                                .withReadTimeout(timeout)))
                .build();
    }
}
