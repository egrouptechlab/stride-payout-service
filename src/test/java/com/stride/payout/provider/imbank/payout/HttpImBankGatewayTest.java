package com.stride.payout.provider.imbank.payout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpImBankGatewayTest {
    private ImBankAccountSettings account() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var account = new ImBankAccountSettings();
        account.setAccountNumber("0123456789");
        account.setChannelId("CH01");
        account.setConsumerKey("key");
        account.setConsumerSecret("secret");
        account.setPublicKey(Base64.getEncoder().encodeToString(
                generator.generateKeyPair().getPublic().getEncoded()));
        return account;
    }

    @Nested
    @DisplayName("A 401 reply, even an unreadable one, is a transport failure that drops the cached token so the next call signs in again")
    class UnauthorizedReplies {
        @Test
        void unreadableUnauthorizedReplyStillDropsTheCachedToken() throws Exception {
            var config = new ImBankConfig();
            config.setBaseUrl("http://imbank.test");
            var builder = RestClient.builder().baseUrl(config.getBaseUrl());
            var server = MockRestServiceServer.bindTo(builder).build();
            var http = builder.build();
            var gateway = new HttpImBankGateway(config, new ObjectMapper(), Clock.systemUTC(), http, http);
            String tokenUrl = config.getBaseUrl() + config.getTokenPath();
            String paymentUrl = config.getBaseUrl() + config.getPaymentPath();
            server.expect(requestTo(tokenUrl))
                    .andRespond(withSuccess("{\"access_token\":\"one\"}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(paymentUrl))
                    .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("<html>revoked</html>"));
            server.expect(requestTo(tokenUrl))
                    .andRespond(withSuccess("{\"access_token\":\"two\"}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(paymentUrl))
                    .andRespond(withSuccess("{\"responseCode\":\"ACCEPTED\"}", MediaType.APPLICATION_JSON));

            var payment = new ImBankPayment("MpesaPayment", "100", Map.of());
            assertThatThrownBy(() -> gateway.pay(account(), "900000000005", payment))
                    .isInstanceOf(ImBankTransportException.class);
            assertThat(gateway.pay(account(), "900000000005", payment).getResponseCode()).isEqualTo("ACCEPTED");
            server.verify();
        }
    }
}
