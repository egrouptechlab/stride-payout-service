package com.stride.shared.http;

import com.stride.shared.util.LogContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Logs every inbound HTTP request this service receives (payout requests, provider callbacks) as
 * two lines, deferred until after the handler chain completes so a {@code payoutId} resolved deep
 * in the call (see {@link LogContext}) is already in MDC when the response line is logged.
 * <ul>
 *   <li>{@code [HTTP][Inbound][Request]}: the matched route, method, and request payload, logged
 *       before the response so a request that never gets a response is still visible;</li>
 *   <li>{@code [HTTP][Inbound][Response]}: status, duration and response payload, at {@code WARN}
 *       for a 4xx/5xx and {@code INFO} otherwise (the body only when
 *       {@code app.http-logging.success-response-bodies} is set, since a success body can be
 *       large); or {@code [HTTP][Inbound][Failure]} when the chain throws.</li>
 * </ul>
 *
 * <p>Bodies go through {@link HttpPayloadSanitizer} (secrets and names redacted, phone/account
 * numbers masked, at most 16 KiB). Skipped entirely for the OAuth token path.</p>
 */
@Slf4j
@Component
public class HttpPayloadLoggingFilter extends OncePerRequestFilter {
    private static final Map<String, String> OPERATIONS = Map.of(
            "POST /payouts", "payout request",
            "POST /callbacks/imbank", "I&M callback",
            "POST /callbacks/daraja/b2c", "Daraja B2C callback");

    private final boolean logSuccessResponseBodies;

    public HttpPayloadLoggingFilter(
            @org.springframework.beans.factory.annotation.Value("${app.http-logging.success-response-bodies:false}")
            boolean logSuccessResponseBodies) {
        this.logSuccessResponseBodies = logSuccessResponseBodies;
    }

    private static String operationFor(HttpServletRequest request) {
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String key = request.getMethod() + " " + (route != null ? route : request.getRequestURI());
        return OPERATIONS.entrySet().stream()
                .filter(entry -> key.startsWith(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseGet(() -> request.getMethod() + " " + request.getRequestURI());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !log.isInfoEnabled() || request.getRequestURI().contains("/oauth/token");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var wrappedRequest = new ContentCachingRequestWrapper(request);
        var wrappedResponse = new ContentCachingResponseWrapper(response);
        String previousExchangeId = MDC.get("httpExchangeId");
        String previousPayoutId = MDC.get(LogContext.PAYOUT_ID);
        MDC.put("httpExchangeId", UUID.randomUUID().toString());
        String operation = operationFor(request);
        long started = System.nanoTime();
        RuntimeException caughtRuntime = null;
        ServletException caughtServlet = null;
        IOException caughtIo = null;
        try {
            chain.doFilter(wrappedRequest, wrappedResponse);
        } catch (ServletException exception) {
            caughtServlet = exception;
            throw exception;
        } catch (IOException exception) {
            caughtIo = exception;
            throw exception;
        } catch (RuntimeException exception) {
            caughtRuntime = exception;
            throw exception;
        } finally {
            Throwable failure = caughtServlet != null ? caughtServlet : caughtIo != null ? caughtIo : caughtRuntime;
            logRequest(operation, wrappedRequest);
            if (failure != null) {
                log.error("[HTTP][Inbound][Failure] {} failed: payoutId={}, method={}, errorType={}",
                        operation, MDC.get(LogContext.PAYOUT_ID), request.getMethod(),
                        failure.getClass().getSimpleName());
            } else {
                logResponse(operation, wrappedResponse, elapsedMillisSince(started));
            }
            wrappedResponse.copyBodyToResponse();
            restoreMdc("httpExchangeId", previousExchangeId);
            restoreMdc(LogContext.PAYOUT_ID, previousPayoutId);
        }
    }

    private static void restoreMdc(String key, String previousValue) {
        if (previousValue == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previousValue);
        }
    }

    private void logRequest(String operation, ContentCachingRequestWrapper request) {
        log.info("[HTTP][Inbound][Request] {} received: payoutId={}, method={}, payload={}",
                operation, MDC.get(LogContext.PAYOUT_ID), request.getMethod(),
                HttpPayloadSanitizer.summarize(request.getContentAsByteArray(),
                        request.getHeader(HttpHeaders.CONTENT_TYPE)));
    }

    private void logResponse(String operation, ContentCachingResponseWrapper response, long durationMs) {
        int status = response.getStatus();
        byte[] body = response.getContentAsByteArray();
        String contentType = response.getHeader(HttpHeaders.CONTENT_TYPE);
        if (status >= 400) {
            log.warn("[HTTP][Inbound][Response] {} responded with an error: payoutId={}, status={}, durationMs={}, payload={}",
                    operation, MDC.get(LogContext.PAYOUT_ID), status, durationMs,
                    HttpPayloadSanitizer.summarize(body, contentType));
        } else if (logSuccessResponseBodies) {
            log.info("[HTTP][Inbound][Response] {} responded: payoutId={}, status={}, durationMs={}, payload={}",
                    operation, MDC.get(LogContext.PAYOUT_ID), status, durationMs,
                    HttpPayloadSanitizer.summarize(body, contentType));
        } else {
            log.info("[HTTP][Inbound][Response] {} responded: payoutId={}, status={}, durationMs={}",
                    operation, MDC.get(LogContext.PAYOUT_ID), status, durationMs);
        }
    }

    private static long elapsedMillisSince(long startedAtNanos) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }
}
