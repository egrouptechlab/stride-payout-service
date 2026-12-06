package com.stride.payout.config;

import com.stride.shared.http.HttpPayloadLoggingInterceptor;
import com.stride.payout.service.webhook.MerchantWebhookDeliveryAdapter;
import java.time.Clock;
import java.util.Map;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Builds the HTTP client used to deliver merchant webhooks. Its timeouts bound each attempt,
 * and its logging interceptor redacts sensitive payload fields.
 */
@Configuration
public class MerchantWebhookRestClientConfig {
    @Bean
    public MerchantWebhookDeliveryAdapter merchantWebhookDeliveryAdapter(WebhookSenderConfig config,
            Clock clock, RestClient.Builder builder) {
        RestClient client = builder.requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
                        ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(config.getTimeout()).withReadTimeout(config.getTimeout())))
                .requestInterceptor(new HttpPayloadLoggingInterceptor("merchant-webhook", null,
                        "merchant webhook delivery", Map.of()))
                .build();
        return new MerchantWebhookDeliveryAdapter(clock, client);
    }
}
