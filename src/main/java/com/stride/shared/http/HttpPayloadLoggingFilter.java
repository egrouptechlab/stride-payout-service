package com.stride.shared.http;

import com.stride.shared.util.LogContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ContentCachingRequestWrapper;

/**
 * Logs every inbound HTTP request this service receives (payout requests, provider callbacks) as
 * up to three lines, deferred until after the handler chain completes so a {@code payoutId}
 * resolved deep in the call (see {@link LogContext}) is already in MDC when they are written.
 * Each line names the operation from {@link #OPERATIONS} (keyed by the matched route
 * <strong>pattern</strong>, e.g. {@code /callbacks/imke/payment/confirmation}, never the resolved
 * path) or, for another route, the handling controller method.
 * <ul>
 *   <li>{@code [HTTP][Inbound][Request]}: method, matched route pattern and the request payload,
 *       logged before the response so a request that never gets a response is still visible;</li>
 *   <li>{@code [HTTP][Inbound][Response]}: status, duration and response payload, at {@code WARN}
 *       for a 4xx/5xx and {@code INFO} otherwise (the body only when
 *       {@code app.http-logging.success-response-bodies} is set, since a success body can be
 *       large); or {@code [HTTP][Inbound][Failure]} when the chain throws.</li>
 * </ul>
 *
 * <p>Each call gets a random {@code exchangeId}, logged on these lines and put in MDC while the
 * request is handled, to pair a request with its response independently of {@code payoutId}.</p>
 *
 * <p>Bodies go through {@link HttpPayloadSanitizer} (secrets and names redacted, phone/account
 * numbers masked, at most 16 KiB). The filter never changes what the caller or the controller
 * sees: the request body is cached, bounded to the sanitizer's limit, as the controller reads it,
 * and the response is streamed to the client as it is written, with only a bounded copy kept for
 * the log. Skipped entirely when {@code INFO} is disabled, and for OAuth/token/auth paths whose
 * bodies are credentials.</p>
 *
 * <p>Ordered to run before Spring Security's filter chain, so a request Security rejects is still
 * logged. A request rejected before routing (never reaching a controller) is logged as
 * {@code unrouted <METHOD>}, with no path, since an unrouted request's resolved path cannot be
 * told apart from one carrying a path-embedded secret.</p>
 *
 * <p>Actuator, ops and config endpoints ({@code /actuator/**}, {@code /ops/**}, {@code /config/**})
 * are skipped entirely: health checks, Prometheus scraping and ops/config dashboard polling hit
 * them every few seconds and would otherwise swamp the log with lines that never carry a
 * {@code payoutId}.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@Slf4j
@RequiredArgsConstructor
public class HttpPayloadLoggingFilter extends OncePerRequestFilter {
    /** Readable names for the payout routes, keyed by method and matched route pattern. */
    private static final Map<String, String> OPERATIONS = Map.of(
            "POST /payout", "payout request",
            "POST /payout/quote", "payout quote",
            "PUT /callbacks/imke/payment/confirmation", "I&M callback",
            "POST /callbacks/imke/payment/confirmation", "I&M callback",
            "POST /callbacks/safke/b2c/confirmation", "Daraja B2C callback");

    @Value("${app.http-logging.success-response-bodies:false}")
    private final boolean logSuccessResponseBodies;

    /** Skips token, auth and actuator endpoints, and everything when {@code INFO} logging is off. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath().toLowerCase(java.util.Locale.ROOT);
        return !log.isInfoEnabled() || path.matches(".*(?:^|/)(?:oauth[^/]*|token|auth)(?:/.*)?")
                || path.startsWith("/actuator/") || path.startsWith("/ops/") || path.startsWith("/config/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var cachedRequest = new ContentCachingRequestWrapper(request, HttpPayloadSanitizer.MAX_BODY_BYTES + 1);
        var capturedResponse = new CapturingResponse(response);
        String exchangeId = UUID.randomUUID().toString();
        String previousExchangeId = MDC.get("httpExchangeId");
        String previousPayoutId = MDC.get(LogContext.PAYOUT_ID);
        MDC.put("httpExchangeId", exchangeId);
        long started = System.nanoTime();
        RequestLogContext context = new RequestLogContext(request, response, cachedRequest, capturedResponse,
                exchangeId, started);
        String failureType = null;
        try {
            chain.doFilter(cachedRequest, capturedResponse);
        } catch (ServletException | IOException | RuntimeException exception) {
            failureType = exception.getClass().getSimpleName();
            throw exception;
        } finally {
            try {
                logExchange(context, failureType);
            } finally {
                restoreMdc("httpExchangeId", previousExchangeId);
                restoreMdc(LogContext.PAYOUT_ID, previousPayoutId);
            }
        }
    }

    private void logExchange(RequestLogContext context, String failureType) {
        HttpServletRequest request = context.getRequest();
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String operation = resolveOperation(request, route);
        log.info("[HTTP][Inbound][Request] {} received: exchangeId={}, payoutId={}, method={}, route={}, payload={}",
                operation, context.getExchangeId(), MDC.get(LogContext.PAYOUT_ID), request.getMethod(),
                route == null ? "[unmatched]" : route,
                HttpPayloadSanitizer.summarize(context.getCachedRequest().getContentAsByteArray(),
                        request.getContentType()));
        if (failureType == null) {
            logResponse(operation, context.getExchangeId(), context.getResponse(), context.getCapturedResponse(),
                    elapsedMillisSince(context.getStarted()));
        } else {
            log.error("[HTTP][Inbound][Failure] {} failed: exchangeId={}, payoutId={}, durationMs={}, errorType={}",
                    operation, context.getExchangeId(), MDC.get(LogContext.PAYOUT_ID),
                    elapsedMillisSince(context.getStarted()), failureType);
        }
    }

    @lombok.Value
    private static class RequestLogContext {
        HttpServletRequest request;
        HttpServletResponse response;
        ContentCachingRequestWrapper cachedRequest;
        CapturingResponse capturedResponse;
        String exchangeId;
        long started;
    }

    private static void restoreMdc(String key, String previousValue) {
        if (previousValue == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previousValue);
        }
    }

    /**
     * The readable name for this call: a named payout route, else the handling controller method
     * ({@code ImBankCallbackController.receive}), else {@code unrouted <METHOD>} when the request
     * never reached a controller — with no path, since an unrouted request's resolved path cannot
     * be told apart from one carrying a path-embedded secret (the I&M callback route).
     */
    private static String resolveOperation(HttpServletRequest request, Object route) {
        if (route != null) {
            String named = OPERATIONS.get(request.getMethod() + " " + route);
            if (named != null) {
                return named;
            }
        }
        if (request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod handler) {
            return handler.getBeanType().getSimpleName() + "." + handler.getMethod().getName();
        }
        return route == null ? "unrouted " + request.getMethod() : request.getMethod() + " " + route;
    }

    /** WARN with the body surfaces a caller-facing error; a success logs status and duration. */
    private void logResponse(String operation, String exchangeId, HttpServletResponse response,
            CapturingResponse capturedResponse, long durationMs) {
        int status = response.getStatus();
        if (status >= 400) {
            log.warn("[HTTP][Inbound][Response] {} responded with an error: exchangeId={}, payoutId={}, "
                    + "status={}, durationMs={}, payload={}",
                    operation, exchangeId, MDC.get(LogContext.PAYOUT_ID), status, durationMs,
                    HttpPayloadSanitizer.summarize(capturedResponse.captured.toByteArray(), response.getContentType()));
        } else if (logSuccessResponseBodies) {
            log.info("[HTTP][Inbound][Response] {} responded: exchangeId={}, payoutId={}, status={}, durationMs={}, "
                    + "payload={}",
                    operation, exchangeId, MDC.get(LogContext.PAYOUT_ID), status, durationMs,
                    HttpPayloadSanitizer.summarize(capturedResponse.captured.toByteArray(), response.getContentType()));
        } else {
            log.info("[HTTP][Inbound][Response] {} responded: exchangeId={}, payoutId={}, status={}, durationMs={}",
                    operation, exchangeId, MDC.get(LogContext.PAYOUT_ID), status, durationMs);
        }
    }

    private static long elapsedMillisSince(long startedAtNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }

    /**
     * Passes every byte straight through to the real response (nothing is buffered or delayed for
     * the client) while keeping a copy of the first {@code MAX_BODY_BYTES + 1} bytes, logged for an
     * error response, or for any response when success bodies are switched on.
     */
    private static class CapturingResponse extends HttpServletResponseWrapper {
        private final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        private ServletOutputStream stream;
        private PrintWriter writer;

        CapturingResponse(HttpServletResponse response) {
            super(response);
        }

        @Override
        public ServletOutputStream getOutputStream() throws IOException {
            if (writer != null) {
                throw new IllegalStateException("Writer already obtained.");
            }
            return getOrCreateStream();
        }

        private ServletOutputStream getOrCreateStream() throws IOException {
            if (stream == null) {
                ServletOutputStream delegate = super.getOutputStream();
                stream = new ServletOutputStream() {
                    @Override
                    public boolean isReady() {
                        return delegate.isReady();
                    }

                    @Override
                    public void setWriteListener(WriteListener listener) {
                        delegate.setWriteListener(listener);
                    }

                    @Override
                    public void write(int value) throws IOException {
                        delegate.write(value);
                        if (captured.size() <= HttpPayloadSanitizer.MAX_BODY_BYTES) {
                            captured.write(value);
                        }
                    }

                    @Override
                    public void write(byte[] bytes, int offset, int length) throws IOException {
                        delegate.write(bytes, offset, length);
                        int remaining = HttpPayloadSanitizer.MAX_BODY_BYTES + 1 - captured.size();
                        if (remaining > 0) {
                            captured.write(bytes, offset, Math.min(length, remaining));
                        }
                    }

                    @Override
                    public void flush() throws IOException {
                        delegate.flush();
                    }

                    @Override
                    public void close() throws IOException {
                        delegate.close();
                    }
                };
            }
            return stream;
        }

        @Override
        public PrintWriter getWriter() throws IOException {
            if (writer == null) {
                if (stream != null) {
                    throw new IllegalStateException("Output stream already obtained.");
                }
                PrintWriter delegate = super.getWriter();
                Charset encoding = Charset.forName(getCharacterEncoding());
                writer = new PrintWriter(new Writer() {
                    @Override
                    public void write(char[] chars, int offset, int length) {
                        delegate.write(chars, offset, length);
                        int remaining = HttpPayloadSanitizer.MAX_BODY_BYTES + 1 - captured.size();
                        if (remaining > 0) {
                            byte[] bytes = new String(chars, offset, Math.min(length, remaining)).getBytes(encoding);
                            captured.write(bytes, 0, Math.min(bytes.length, remaining));
                        }
                    }

                    @Override
                    public void flush() {
                        delegate.flush();
                    }

                    @Override
                    public void close() {
                        delegate.close();
                    }
                });
            }
            return writer;
        }

        @Override
        public void resetBuffer() {
            super.resetBuffer();
            captured.reset();
        }

        @Override
        public void reset() {
            super.reset();
            captured.reset();
            writer = null;
            stream = null;
        }
    }
}
