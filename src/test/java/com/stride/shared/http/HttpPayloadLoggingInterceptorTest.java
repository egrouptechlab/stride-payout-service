package com.stride.shared.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.shared.util.LogContext;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpPayloadLoggingInterceptorTest {
    private final Logger logger = (Logger) LoggerFactory.getLogger(HttpPayloadLoggingInterceptor.class);

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    private Level previousLevel;

    @BeforeEach
    void captureLogs() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void restoreLogging() {
        logger.detachAppender(logs);
        logger.setLevel(previousLevel);
        logs.stop();
        MDC.clear();
    }

    private String messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    @Nested
    @DisplayName("Outbound provider calls are logged with secrets redacted and phones masked, errors at WARN, and OAuth calls never")
    class WhatIsLogged {
        @Test
        void logsRedactedSecretsAndMaskedPhonesButPreservesTheWirePayloads() {
            var builder = RestClient.builder().baseUrl("https://provider.example")
                    .requestInterceptor(new HttpPayloadLoggingInterceptor("test-provider", "/custom/auth"));
            var server = MockRestServiceServer.bindTo(builder).build();
            String request = "{\"Amount\":10,\"Password\":\"private-secret\",\"PhoneNumber\":\"254712345678\"}";
            String response = "{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_CO_abc\",\"message\":\"a message\"}";
            server.expect(requestTo("https://provider.example/push"))
                    .andExpect(content().string(request)).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

            String actual = builder.build().post().uri("/push").contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(String.class);
            assertThat(actual).isEqualTo(response);
            assertThat(messages()).contains("[Request]", "[Response]", "ws_CO_abc", "payoutId=",
                            "\"PhoneNumber\":\"254712***678\"", "\"message\":\"a message\"")
                    .doesNotContain("private-secret", "https://provider.example");
            assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsOnly(Level.INFO);
            server.verify();
        }

        @Test
        void logsAProviderErrorResponseAtWarnInsteadOfInfo() {
            var builder = RestClient.builder().baseUrl("https://provider.example")
                    .requestInterceptor(new HttpPayloadLoggingInterceptor("test-provider", null));
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("https://provider.example/push")).andRespond(
                    org.springframework.test.web.client.response.MockRestResponseCreators
                            .withStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
                            .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"bad request\"}"));

            assertThatThrownBy(() -> builder.build().get().uri("/push").retrieve().body(String.class))
                    .isInstanceOf(org.springframework.web.client.HttpClientErrorException.class);

            assertThat(logs.list).filteredOn(event -> event.getFormattedMessage().contains("[Response]"))
                    .extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
            server.verify();
        }

        @Test
        void excludesOAuthIncludingACustomPathAndQuery() {
            var builder = RestClient.builder().baseUrl("https://provider.example")
                    .requestInterceptor(new HttpPayloadLoggingInterceptor("test-provider", "/custom/auth?grant_type=test"));
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("https://provider.example/custom/auth?grant_type=test"))
                    .andRespond(withSuccess("{\"access_token\":\"private-token\"}", MediaType.APPLICATION_JSON));
            builder.build().get().uri("/custom/auth?grant_type=test").retrieve().body(String.class);
            assertThat(logs.list).isEmpty();
            server.verify();
        }
    }

    @Nested
    @DisplayName("Logging never alters the call: oversized responses pass through intact, and a transport failure is reported without sensitive messages or a retry")
    class CallSafety {
        @Test
        void preservesResponsesLargerThanTheLoggingLimit() {
            String response = "{\"message\":\"" + "x".repeat(HttpPayloadSanitizer.MAX_BODY_BYTES * 2) + "\"}";
            var builder = RestClient.builder().requestInterceptor(new HttpPayloadLoggingInterceptor("test", null));
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("https://provider.example/push"))
                    .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
            assertThat(builder.build().get().uri("https://provider.example/push").retrieve().body(String.class))
                    .isEqualTo(response);
            assertThat(messages()).contains("[body-over-limit]");
            server.verify();
        }

        @Test
        void reportsTransportFailureWithoutLoggingSensitiveExceptionMessagesOrRetrying() {
            var interceptor = new HttpPayloadLoggingInterceptor("test", null);
            var request = new MockClientHttpRequest();
            request.setURI(URI.create("https://provider.example/push"));
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            assertThatThrownBy(() -> interceptor.intercept(request, new byte[0], (http, body) -> {
                calls.incrementAndGet();
                throw new IOException("private-token");
            })).isInstanceOf(IOException.class);
            assertThat(calls.get()).isEqualTo(1);
            assertThat(messages()).contains("[Failure]", "IOException").doesNotContain("private-token");
            assertThat(logs.list).filteredOn(event -> event.getFormattedMessage().contains("[Failure]"))
                    .extracting(ILoggingEvent::getLevel).containsExactly(Level.ERROR);
        }
    }

    @Nested
    @DisplayName("Each call logs the payoutId that was in MDC on its own thread, never another thread's")
    class Correlation {
        @Test
        void concurrentCallsOnDifferentThreadsEachLogOnlyTheirOwnPayoutId() throws InterruptedException {
            var interceptor = new HttpPayloadLoggingInterceptor("test", null);
            var start = new CountDownLatch(2);
            var done = new CountDownLatch(2);
            Runnable call = () -> {
                try {
                    start.countDown();
                    start.await();
                    var request = new MockClientHttpRequest();
                    request.setURI(URI.create("https://provider.example/push"));
                    interceptor.intercept(request, new byte[0], (http, body) -> new MockClientHttpResponse(
                            "{}".getBytes(StandardCharsets.UTF_8), HttpStatus.OK));
                } catch (IOException | InterruptedException e) {
                    throw new RuntimeException(e);
                } finally {
                    done.countDown();
                }
            };
            var threadA = new Thread(() -> {
                MDC.put(LogContext.PAYOUT_ID, "111");
                call.run();
            });
            var threadB = new Thread(() -> {
                MDC.put(LogContext.PAYOUT_ID, "222");
                call.run();
            });
            threadA.start();
            threadB.start();
            done.await();

            assertThat(messages()).contains("payoutId=111", "payoutId=222");
            logs.list.forEach(event -> {
                String message = event.getFormattedMessage();
                if (message.contains("payoutId=111")) {
                    assertThat(message).doesNotContain("payoutId=222");
                } else if (message.contains("payoutId=222")) {
                    assertThat(message).doesNotContain("payoutId=111");
                }
            });
        }
    }
}
