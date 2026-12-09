package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpDarajaB2cGatewayTest {
    private final DarajaB2cConfig properties = new DarajaB2cConfig();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T12:00:00Z"), ZoneOffset.UTC);

    private DarajaB2cAccountSettings accountSettings() {
        DarajaB2cAccountSettings settings = new DarajaB2cAccountSettings();
        settings.setShortcode("600000");
        settings.setConsumerKey("key");
        settings.setConsumerSecret("secret");
        settings.setInitiatorName("initiator");
        settings.setSecurityCredential("credential");
        settings.setResultUrl("https://example.com/result");
        settings.setTimeoutUrl("https://example.com/timeout");
        settings.setCommandIds(Map.of("BUSINESS", "BusinessPayment"));
        return settings;
    }

    @Test
    void sendsATillOrPaybillPaymentToTheB2bPathWithTheShortcodesToken() {
        properties.setBaseUrl("https://sandbox.safaricom.co.ke");
        properties.setPaybills(Map.of("payout1", accountSettings()));
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/oauth/v1/generate?grant_type=client_credentials"))
                .andRespond(withSuccess("{\"access_token\":\"tok\",\"expires_in\":\"3599\"}", APPLICATION_JSON));
        server.expect(requestTo("/mpesa/b2b/v1/paymentrequest"))
                .andExpect(jsonPath("$.CommandID").value("BusinessPayBill"))
                .andExpect(jsonPath("$.RecieverIdentifierType").value("4"))
                .andRespond(withSuccess("{\"ResponseCode\":\"0\",\"ConversationID\":\"AG_2\"}", APPLICATION_JSON));
        HttpDarajaB2cGateway gateway = new HttpDarajaB2cGateway(properties, clock, builder.build());
        DarajaB2bRequest request = new DarajaB2bRequest();
        request.setCommandId("BusinessPayBill");

        DarajaB2cAck ack = gateway.submitB2b(request, new DarajaB2cAccount(accountSettings()));

        assertThat(ack.getResponseCode()).isEqualTo("0");
        assertThat(ack.getConversationId()).isEqualTo("AG_2");
        server.verify();
    }
}
