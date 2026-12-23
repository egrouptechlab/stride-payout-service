package com.stride.payout.provider.imbank.payout;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.PreDispatchException;
import java.net.SocketException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpImBankGatewayTest {
    private final ImBankConfig config = new ImBankConfig();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-23T07:00:00Z"), ZoneOffset.UTC);
    private final RestClient.Builder tokenBuilder = RestClient.builder();
    private final RestClient.Builder paymentBuilder = RestClient.builder();
    private final MockRestServiceServer tokenServer = MockRestServiceServer.bindTo(tokenBuilder).build();
    private final MockRestServiceServer paymentServer = MockRestServiceServer.bindTo(paymentBuilder).build();
    private final HttpImBankGateway gateway = new HttpImBankGateway(config, new ObjectMapper(), clock,
            tokenBuilder.build(), paymentBuilder.build());
    private final ImBankPayment payment = new ImBankPayment("PESALINK", "100.00", Map.of());

    private ImBankAccountSettings account() {
        ImBankAccountSettings settings = new ImBankAccountSettings();
        settings.setAccountNumber("0012345678");
        settings.setConsumerKey("key");
        settings.setConsumerSecret("secret");
        settings.setChannelId("channel");
        settings.setPublicKey("public-key");
        settings.setSenderName("Stride");
        return settings;
    }

    @Test
    void payReportsAnUnreachableTokenEndpointAsPreDispatchAndNeverCallsMakePayment() {
        tokenServer.expect(requestTo(config.getTokenPath()))
                .andRespond(withException(new SocketException("Connection reset")));
        paymentServer.expect(never(), requestTo(config.getPaymentPath()));

        assertThatThrownBy(() -> gateway.pay(account(), "900000000001", payment))
                .isInstanceOf(PreDispatchException.class)
                .hasRootCauseInstanceOf(SocketException.class);
        tokenServer.verify();
        paymentServer.verify();
    }

    @Test
    void payReportsATokenReplyWithoutAnAccessTokenAsPreDispatchAndNeverCallsMakePayment() {
        tokenServer.expect(requestTo(config.getTokenPath()))
                .andRespond(withSuccess("{\"expires_in\":3600}", APPLICATION_JSON));
        paymentServer.expect(never(), requestTo(config.getPaymentPath()));

        assertThatThrownBy(() -> gateway.pay(account(), "900000000001", payment))
                .isInstanceOf(PreDispatchException.class);
        tokenServer.verify();
        paymentServer.verify();
    }
}
