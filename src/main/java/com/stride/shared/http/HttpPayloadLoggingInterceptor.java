package com.stride.shared.http;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import com.stride.shared.util.LogContext;
import org.slf4j.MDC;

/**
 * Logs every outbound HTTP call made through the {@code RestClient} it is attached to (I&M,
 * Daraja B2C; see {@code ProviderHttpClients}) as two lines. Each line names the operation in its
 * message ({@code I&M MakePayment sending}, {@code Daraja B2C payment responded}) so a call can be
 * identified without reading its fields; the operation comes from the request path (see the
 * constructor), never the URL itself.
 * <ul>
 *   <li>{@code [HTTP][Outbound][Request]}: client name, method, request body, and the
 *       {@code payoutId} from MDC to tie the call to a payout;</li>
 *   <li>{@code [HTTP][Outbound][Response]}: status, duration and response body, at {@code WARN} for a
 *       4xx/5xx and {@code INFO} otherwise; or {@code [HTTP][Outbound][Failure]} when no response
 *       arrived (timeout, connection error).</li>
 * </ul>
 *
 * <p>Bodies go through {@link HttpPayloadSanitizer} (secrets and names redacted, phone/account
 * numbers masked, at most 16 KiB). URLs and headers are never logged, since they can carry
 * credentials.</p>
 *
 * <p>To log the response body without taking it from the caller, the interceptor reads its first
 * {@code MAX_BODY_BYTES + 1} bytes and hands back a response that replays those bytes followed by the
 * unread rest, so the caller still receives the full body. That read happens before the caller gets
 * the response and is bounded by the client's read timeout.</p>
 *
 * <p>Skipped when {@code INFO} is disabled, and for the client's OAuth path, whose bodies are
 * credentials.</p>
 */
@Slf4j
public class HttpPayloadLoggingInterceptor implements ClientHttpRequestInterceptor {
    private final String client;
    private final String oauthPath;
    private final String defaultOperation;
    private final Map<String, String> operationsByPath;

    /** A client whose calls are all one operation, named after the client ({@code "<client> call"}). */
    public HttpPayloadLoggingInterceptor(String client, String oauthPath) {
        this(client, oauthPath, client + " call", Map.of());
    }

    /**
     * @param client           short name logged on every line to tell the external services apart
     *                         (for example {@code "imbank"})
     * @param oauthPath        the client's token endpoint, never logged; {@code null} or blank if none
     * @param defaultOperation readable name for a call matching no entry in {@code operationsByPath}
     * @param operationsByPath configured endpoint path (a query string is ignored) to the readable
     *                         operation name a call to it is logged as; blank paths are skipped
     */
    public HttpPayloadLoggingInterceptor(String client, String oauthPath, String defaultOperation,
            Map<String, String> operationsByPath) {
        this.client = client;
        this.oauthPath = extractPath(oauthPath);
        this.defaultOperation = defaultOperation;
        Map<String, String> operations = new LinkedHashMap<>();
        operationsByPath.forEach((path, operation) -> {
            String normalized = extractPath(path);
            if (normalized != null) {
                operations.put(normalized, operation);
            }
        });
        this.operationsByPath = Map.copyOf(operations);
    }

    private static String extractPath(String path) {
        return path == null || path.isBlank() ? null : URI.create(path.strip()).getPath();
    }

    private String resolveOperation(HttpRequest request) {
        String path = request.getURI().getPath();
        return operationsByPath.entrySet().stream()
                .filter(entry -> path.endsWith(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(defaultOperation);
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (!log.isInfoEnabled() || (oauthPath != null && request.getURI().getPath().endsWith(oauthPath))) {
            return execution.execute(request, body);
        }
        long started = System.nanoTime();
        String operation = resolveOperation(request);
        log.info("[HTTP][Outbound][Request] {} sending: payoutId={}, client={}, method={}, payload={}",
                operation, MDC.get(LogContext.PAYOUT_ID), client, request.getMethod(),
                HttpPayloadSanitizer.summarize(body, request.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)));
        ClientHttpResponse response = null;
        try {
            response = execution.execute(request, body);
            InputStream responseBody = response.getBody();
            byte[] prefix = responseBody.readNBytes(HttpPayloadSanitizer.MAX_BODY_BYTES + 1);
            logResponse(operation, response, prefix, elapsedMillisSince(started));
            return new ReplayableResponse(response, prefix, responseBody);
        } catch (IOException | RuntimeException exception) {
            if (response != null) response.close();
            log.error("[HTTP][Outbound][Failure] {} failed, no response: client={}, durationMs={}, errorType={}",
                    operation, client, elapsedMillisSince(started), exception.getClass().getSimpleName());
            throw exception;
        }
    }

    /** WARN surfaces a provider-side error response without needing to inspect the payload. */
    private void logResponse(String operation, ClientHttpResponse response, byte[] bodyPrefix, long durationMs)
            throws IOException {
        int status = response.getStatusCode().value();
        String payload = HttpPayloadSanitizer.summarize(bodyPrefix, response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        if (status >= 400) {
            log.warn("[HTTP][Outbound][Response] {} responded with an error: client={}, status={}, durationMs={}, payload={}",
                    operation, client, status, durationMs, payload);
        } else {
            log.info("[HTTP][Outbound][Response] {} responded: client={}, status={}, durationMs={}, payload={}",
                    operation, client, status, durationMs, payload);
        }
    }

    private static long elapsedMillisSince(long startedAtNanos) {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }

    /** The original response, whose body is the already-read prefix followed by the unread rest. */
    private static class ReplayableResponse implements ClientHttpResponse {
        private final ClientHttpResponse delegate;
        private final InputStream body;

        ReplayableResponse(ClientHttpResponse delegate, byte[] prefix, InputStream remaining) {
            this.delegate = delegate;
            this.body = new SequenceInputStream(new ByteArrayInputStream(prefix), remaining);
        }

        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return delegate.getStatusCode();
        }

        @Override
        public String getStatusText() throws IOException {
            return delegate.getStatusText();
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }

        @Override
        public InputStream getBody() {
            return body;
        }

        @Override
        public void close() {
            delegate.close();
        }
    }
}
