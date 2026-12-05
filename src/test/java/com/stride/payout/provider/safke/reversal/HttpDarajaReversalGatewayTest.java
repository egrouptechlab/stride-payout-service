package com.stride.payout.provider.safke.reversal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.stride.payout.provider.safke.b2c.DarajaB2cAccount;
import com.stride.payout.provider.safke.b2c.DarajaB2cAck;
import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpDarajaReversalGatewayTest {
    private final DarajaB2cConfig properties = new DarajaB2cConfig();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);

    private DarajaB2cAccountSettings accountSettings() {
        DarajaB2cAccountSettings settings = new DarajaB2cAccountSettings();
        settings.setShortcode("600000");
        settings.setConsumerKey("key");
        settings.setConsumerSecret("secret");
        settings.setInitiatorName("initiator");
        settings.setSecurityCredential("credential");
        settings.setResultUrl("https://example.com/result");
        settings.setTimeoutUrl("https://example.com/timeout");
        settings.setReversalResultUrl("https://example.com/reversal-result");
        settings.setReversalTimeoutUrl("https://example.com/reversal-timeout");
        settings.setCommandIds(Map.of());
        return settings;
    }

    @Test
    void submitsToTheConfiguredReversalPathAndReturnsTheAck() {
        properties.setBaseUrl("https://sandbox.safaricom.co.ke");
        properties.setPaybills(Map.of("payout1", accountSettings()));
        DarajaB2cAccount account = new DarajaB2cAccount(accountSettings());

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/oauth/v1/generate?grant_type=client_credentials"))
                .andRespond(withSuccess("{\"access_token\":\"tok\",\"expires_in\":\"3599\"}", APPLICATION_JSON));
        server.expect(requestTo("/mpesa/reversal/v1/request"))
                .andRespond(withSuccess("{\"ResponseCode\":\"0\",\"ConversationID\":\"AG_1\"}", APPLICATION_JSON));
        HttpDarajaReversalGateway gateway = new HttpDarajaReversalGateway(properties, clock, builder.build());

        DarajaReversalRequest request = new DarajaReversalRequest();
        DarajaB2cAck ack = gateway.submit(request, account);

        assertThat(ack.getResponseCode()).isEqualTo("0");
        assertThat(ack.getConversationId()).isEqualTo("AG_1");
    }
}
