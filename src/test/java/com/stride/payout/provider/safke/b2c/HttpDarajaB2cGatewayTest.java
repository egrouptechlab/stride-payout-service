package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.stride.payout.provider.safke.config.DarajaB2cAccountSettings;
import com.stride.payout.provider.safke.config.DarajaB2cConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpDarajaB2cGatewayTest {
    @Nested
    @DisplayName("The gateway signs in once and reuses the token, treating the B2C acknowledgement as queued")
    class OAuth {
        @Test
        void fetchesOauthOnceAndTreatsB2cAcknowledgementAsQueued() {
            var config = new DarajaB2cConfig();
            config.setBaseUrl("https://sandbox.example.test");
            var configured = new DarajaB2cAccountSettings();
            configured.setShortcode("600000");
            configured.setConsumerKey("key");
            configured.setConsumerSecret("secret");
            config.setPaybills(Map.of("payout1", configured));
            var builder = RestClient.builder().baseUrl(config.getBaseUrl());
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("https://sandbox.example.test/oauth/v1/generate?grant_type=client_credentials"))
                    .andExpect(header("Authorization", "Basic a2V5OnNlY3JldA=="))
                    .andRespond(withSuccess("{\"access_token\":\"test-token\",\"expires_in\":\"3599\"}", MediaType.APPLICATION_JSON));
            for (int i = 0; i < 2; i++) {
                server.expect(requestTo("https://sandbox.example.test/mpesa/b2c/v1/paymentrequest"))
                        .andExpect(header("Authorization", "Bearer test-token"))
                        .andRespond(withSuccess("{\"ResponseCode\":\"0\",\"ConversationID\":\"C1\"}", MediaType.APPLICATION_JSON));
            }
            var gateway = new HttpDarajaB2cGateway(config,
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), builder.build());
            configured.setInitiatorName("initiator");
            configured.setSecurityCredential("encrypted");
            configured.setResultUrl("https://callback.test/result");
            configured.setTimeoutUrl("https://callback.test/timeout");
            configured.setCommandIds(Map.of("BUSINESS", "BusinessPayment"));
            var account = new DarajaB2cAccount(configured);
            var request = new DarajaB2cRequest();
            request.setInitiatorName("initiator");
            request.setSecurityCredential("encrypted");
            request.setCommandId("BusinessPayment");
            request.setAmount(100);
            request.setPartyA("600000");
            request.setPartyB("254712345678");
            request.setRemarks("ref");
            request.setQueueTimeOutUrl(account.getTimeoutUrl());
            request.setResultUrl(account.getResultUrl());
            request.setOccasion("");
            assertThat(gateway.submit(request, account).getConversationId()).isEqualTo("C1");
            assertThat(gateway.submit(request, account).getConversationId()).isEqualTo("C1");
            server.verify();
        }
    }

    @Nested
    @DisplayName("A 401 on submission is reported as HTTP_401 and drops the cached token so the next call signs in again")
    class Unauthorized {
        @Test
        void unauthorizedSubmissionIsRejectedAsBeforeAndDropsTheCachedToken() {
            var config = new DarajaB2cConfig();
            config.setBaseUrl("https://sandbox.example.test");
            var configured = new DarajaB2cAccountSettings();
            configured.setShortcode("600000");
            configured.setConsumerKey("key");
            configured.setConsumerSecret("secret");
            configured.setInitiatorName("initiator");
            configured.setSecurityCredential("encrypted");
            configured.setResultUrl("https://callback.test/result");
            configured.setTimeoutUrl("https://callback.test/timeout");
            configured.setCommandIds(Map.of("BUSINESS", "BusinessPayment"));
            config.setPaybills(Map.of("payout1", configured));
            var builder = RestClient.builder().baseUrl(config.getBaseUrl());
            var server = MockRestServiceServer.bindTo(builder).build();
            String oauth = "https://sandbox.example.test/oauth/v1/generate?grant_type=client_credentials";
            String payment = "https://sandbox.example.test/mpesa/b2c/v1/paymentrequest";
            server.expect(requestTo(oauth)).andRespond(withSuccess(
                    "{\"access_token\":\"one\",\"expires_in\":\"3599\"}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(payment)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
            server.expect(requestTo(oauth)).andRespond(withSuccess(
                    "{\"access_token\":\"two\",\"expires_in\":\"3599\"}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(payment)).andExpect(header("Authorization", "Bearer two"))
                    .andRespond(withSuccess("{\"ResponseCode\":\"0\",\"ConversationID\":\"C2\"}",
                            MediaType.APPLICATION_JSON));
            var gateway = new HttpDarajaB2cGateway(config,
                    Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC), builder.build());
            var account = new DarajaB2cAccount(configured);

            assertThat(gateway.submit(new DarajaB2cRequest(), account).getResponseCode()).isEqualTo("HTTP_401");
            assertThat(gateway.submit(new DarajaB2cRequest(), account).getConversationId()).isEqualTo("C2");
            server.verify();
        }
    }
}
