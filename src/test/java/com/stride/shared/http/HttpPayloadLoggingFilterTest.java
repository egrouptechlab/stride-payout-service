package com.stride.shared.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.shared.util.LogContext;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

class HttpPayloadLoggingFilterTest {
    private final Logger logger = (Logger) LoggerFactory.getLogger(HttpPayloadLoggingFilter.class);

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    private final HttpPayloadLoggingFilter filter = new HttpPayloadLoggingFilter(false);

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
        MDC.remove("httpExchangeId");
        MDC.remove(LogContext.PAYOUT_ID);
    }

    private MockHttpServletRequest request(String path, String body) {
        return request("POST", path, body);
    }

    private MockHttpServletRequest request(String method, String path, String body) {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private String messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    @Nested
    @DisplayName("The filter runs before Spring Security, matching the spec/plan's required @Order")
    class Ordering {
        @Test
        void runsAtHighestPrecedencePlusTen() {
            Order order = HttpPayloadLoggingFilter.class.getAnnotation(Order.class);
            assertThat(order).isNotNull();
            assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE + 10);
        }
    }

    @Nested
    @DisplayName("A request's matched route pattern is logged, never a resolved path that could carry a path-embedded secret, and an unrouted request logs no path at all")
    class RouteNeverLeaksAPathSecret {
        @Test
        void logsTheMatchedRoutePatternNotTheResolvedPathContainingASecret() throws Exception {
            String secretPath = "/api/v1/callbacks/imbank/12/TOP-SECRET-PATH-VALUE";
            var request = request("PUT", secretPath, "{}");
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                    "/callbacks/imbank/{payoutAccountId}/{secret}");
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");

            filter.doFilter(request, response, (incoming, outgoing) -> outgoing.getWriter().write("{}"));

            assertThat(messages()).contains("I&M callback", "/callbacks/imbank/{payoutAccountId}/{secret}")
                    .doesNotContain("TOP-SECRET-PATH-VALUE", secretPath);
        }

        @Test
        void logsTheMatchedRoutePatternForAPostImBankCallbackToo() throws Exception {
            String secretPath = "/api/v1/callbacks/imbank/12/TOP-SECRET-PATH-VALUE";
            var request = request("POST", secretPath, "{}");
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                    "/callbacks/imbank/{payoutAccountId}/{secret}");
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");

            filter.doFilter(request, response, (incoming, outgoing) -> outgoing.getWriter().write("{}"));

            assertThat(messages()).contains("I&M callback").doesNotContain("TOP-SECRET-PATH-VALUE", secretPath);
        }

        @Test
        void anUnroutedRequestLogsNoPathAtAll() throws Exception {
            String secretPath = "/api/v1/callbacks/imbank/12/TOP-SECRET-PATH-VALUE";
            var request = request("GET", secretPath, "");
            // No BEST_MATCHING_PATTERN_ATTRIBUTE set: rejected before routing (e.g. security, or a 404).
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            response.setStatus(405);

            filter.doFilter(request, response, (incoming, outgoing) -> {
                ((jakarta.servlet.http.HttpServletResponse) outgoing).setStatus(405);
                outgoing.getWriter().write("{}");
            });

            assertThat(messages()).contains("unrouted GET").doesNotContain("TOP-SECRET-PATH-VALUE", secretPath);
        }
    }

    @Nested
    @DisplayName("Inbound request bodies are logged, success response bodies only when switched on, errors at WARN with their body, OAuth never, and nothing at all when disabled")
    class WhatIsLogged {
        @Test
        void logsTheRequestBodyButNotASuccessfulResponseBodyWithoutChangingEither() throws Exception {
            String body = "{\"amount\":10,\"recipientIdentifier\":\"254712345678\",\"password\":\"secret-password-value\"}";
            var request = request("/payout", body);
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/payout");
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            MDC.put("httpExchangeId", "previous-id");
            filter.doFilter(request, response, (incoming, outgoing) -> {
                assertThat(new String(incoming.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(body);
                assertThat(MDC.get("httpExchangeId")).isNotEqualTo("previous-id");
                outgoing.getWriter().write("{\"success\":true,\"message\":\"a response message\"}");
            });
            assertThat(response.getContentAsString()).isEqualTo("{\"success\":true,\"message\":\"a response message\"}");
            assertThat(messages()).contains("[Inbound][Request]", "[Inbound][Response]", "payout request",
                            "\"amount\":10", "\"recipientIdentifier\":\"254712***678\"")
                    .doesNotContain("secret-password-value", "254712345678", "a response message");
            assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsOnly(Level.INFO);
            assertThat(MDC.get("httpExchangeId")).isEqualTo("previous-id");
        }

        @Test
        void logsASuccessfulResponseBodyWhenSwitchedOn() throws Exception {
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            new HttpPayloadLoggingFilter(true).doFilter(request("/payout", "{}"), response, (incoming, outgoing) ->
                    outgoing.getWriter().write("{\"success\":true,\"message\":\"a response message\"}"));
            assertThat(messages()).contains("[Inbound][Response]", "a response message");
        }

        @Test
        void logsACallerFacingErrorResponseAtWarnWithItsBody() throws Exception {
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            filter.doFilter(request("/payout", "{}"), response, (incoming, outgoing) -> {
                ((jakarta.servlet.http.HttpServletResponse) outgoing).setStatus(422);
                outgoing.getWriter().write("{\"success\":false,\"errorCode\":\"PROVIDER_DISABLED\"}");
            });
            assertThat(logs.list).filteredOn(event -> event.getFormattedMessage().contains("[Response]"))
                    .extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
            assertThat(messages()).contains("PROVIDER_DISABLED");
        }

        @Test
        void excludesOAuthEntirely() throws Exception {
            var response = new MockHttpServletResponse();
            filter.doFilter(request("/oauth/token", "{\"password\":\"secret\"}"), response, (incoming, outgoing) -> {
                incoming.getInputStream().readAllBytes();
                outgoing.getWriter().write("{\"access_token\":\"secret\"}");
            });
            assertThat(logs.list).isEmpty();
        }

        @Test
        void disabledLoggingDoesNotWrapOrReadTraffic() throws Exception {
            logger.setLevel(Level.WARN);
            var request = request("/payout", "{\"password\":\"secret\"}");
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (incoming, outgoing) -> {
                assertThat(incoming).isSameAs(request);
                assertThat(outgoing).isSameAs(response);
            });
            assertThat(logs.list).isEmpty();
        }
    }

    @Nested
    @DisplayName("Logging never changes the traffic: large or malformed bodies pass through with only safe markers logged, buffer resets are respected, and an unhandled failure is reported, not logged as success")
    class TrafficSafety {
        @Test
        void preservesLargeAndMalformedBodiesAndLogsOnlySafeMarkers() throws Exception {
            String body = "secret".repeat(HttpPayloadSanitizer.MAX_BODY_BYTES);
            var request = request("POST", "/callbacks/safke/b2c/confirmation", body);
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/callbacks/safke/b2c/confirmation");
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            filter.doFilter(request, response, (incoming, outgoing) -> {
                assertThat(incoming.getInputStream().readAllBytes()).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
                outgoing.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            });
            assertThat(response.getContentAsString()).isEqualTo(body);
            assertThat(messages()).contains("[body-over-limit]").doesNotContain("secretsecretsecret");
        }

        @Test
        void respectsResponseBufferReset() throws Exception {
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            filter.doFilter(request("/payout", "{}"), response, (incoming, outgoing) -> {
                ((jakarta.servlet.http.HttpServletResponse) outgoing).setStatus(400);
                outgoing.getWriter().write("{\"amount\":99}");
                outgoing.resetBuffer();
                outgoing.getWriter().write("{\"amount\":10}");
            });
            assertThat(response.getContentAsString()).isEqualTo("{\"amount\":10}");
            assertThat(messages()).contains("\"amount\":10").doesNotContain("\"amount\":99");
        }

        @Test
        void reportsAnUnhandledFailureInsteadOfLoggingAnUnfinishedSuccessResponse() {
            assertThatThrownBy(() -> filter.doFilter(request("/payout", "{}"), new MockHttpServletResponse(),
                    (incoming, outgoing) -> {
                        throw new IllegalStateException("private-detail");
                    })).isInstanceOf(IllegalStateException.class);
            assertThat(messages()).contains("[Inbound][Failure]", "IllegalStateException")
                    .doesNotContain("[Inbound][Response]", "private-detail");
            assertThat(logs.list).filteredOn(event -> event.getFormattedMessage().contains("[Failure]"))
                    .extracting(ILoggingEvent::getLevel).containsExactly(Level.ERROR);
            assertThat(MDC.get("httpExchangeId")).isNull();
        }
    }

    @Nested
    @DisplayName("payoutId set deep in the call is on the deferred log events, and MDC is restored to its prior value afterward")
    class PayoutIdCorrelation {
        @Test
        void capturesThePayoutIdSetDeepInTheCallOnTheRequestAndResponseLogEvents() throws Exception {
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            filter.doFilter(request("/payout", "{}"), response, (incoming, outgoing) -> {
                LogContext.putPayoutId(7L);
                outgoing.getWriter().write("{}");
            });
            assertThat(logs.list).hasSizeGreaterThanOrEqualTo(2)
                    .allSatisfy(event -> assertThat(event.getMDCPropertyMap().get(LogContext.PAYOUT_ID)).isEqualTo("7"));
            assertThat(MDC.get(LogContext.PAYOUT_ID)).isNull();
        }

        @Test
        void restoresPayoutIdToItsPriorValueAfterwards() throws Exception {
            MDC.put(LogContext.PAYOUT_ID, "99");
            var response = new MockHttpServletResponse();
            response.setContentType("application/json");
            filter.doFilter(request("/payout", "{}"), response, (incoming, outgoing) -> {
                LogContext.putPayoutId(7L);
                outgoing.getWriter().write("{}");
            });
            assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("99");
        }
    }
}
