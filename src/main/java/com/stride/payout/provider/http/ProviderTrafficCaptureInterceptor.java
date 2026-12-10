package com.stride.payout.provider.http;

import com.stride.shared.util.LogContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Captures every outbound provider request and its full, unredacted response, alongside the
 * sanitized logging {@code HttpPayloadLoggingInterceptor} already does. Skipped for the client's
 * OAuth path, whose bodies are credentials, never provider traffic; a {@code null} recorder
 * disables capture for every call this interceptor's client makes, for a client dedicated
 * entirely to token exchange (so there is no non-credential path to still capture).
 */
@Slf4j
public class ProviderTrafficCaptureInterceptor implements ClientHttpRequestInterceptor {
    private final String client;
    private final String oauthPath;
    private final String defaultOperation;
    private final Map<String, String> operationsByPath;
    private final ProviderOutboundCallRecorder recorder;

    public ProviderTrafficCaptureInterceptor(String client, String oauthPath, String defaultOperation,
            Map<String, String> operationsByPath, ProviderOutboundCallRecorder recorder) {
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
        this.recorder = recorder;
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
        if (recorder == null || (oauthPath != null && request.getURI().getPath().endsWith(oauthPath))) {
            return execution.execute(request, body);
        }
        String operation = resolveOperation(request);
        Long payoutId = Optional.ofNullable(MDC.get(LogContext.PAYOUT_ID)).map(Long::valueOf).orElse(null);
        String requestBody = new String(body, StandardCharsets.UTF_8);
        ClientHttpResponse response = null;
        try {
            response = execution.execute(request, body);
            byte[] fullBody = response.getBody().readAllBytes();
            int status = response.getStatusCode().value();
            recordSafely(operation, payoutId, requestBody, status, new String(fullBody, StandardCharsets.UTF_8));
            return new ReplayedResponse(response, fullBody);
        } catch (IOException | RuntimeException exception) {
            if (response != null) response.close();
            recordSafely(operation, payoutId, requestBody, null, null);
            throw exception;
        }
    }

    /**
     * {@link ProviderOutboundCallRecorder#record} already swallows its own failures; this is
     * defense-in-depth so a future regression there surfaces as a dropped capture, never as a
     * transport-layer exception that replaces the real response or a real transport failure.
     */
    private void recordSafely(String operation, Long payoutId, String requestBody, Integer status,
            String responseBody) {
        try {
            recorder.record(client, operation, payoutId, requestBody, status, responseBody);
        } catch (RuntimeException recordingFailure) {
            log.warn("[ProviderOutboundCall][NotCaptured] recorder.record itself threw, which it should "
                    + "never do; the outbound call proceeds unaffected. client={}, operation={}",
                    client, operation, recordingFailure);
        }
    }

    /** The original response, whose body is served from the bytes already read to capture it. */
    private static class ReplayedResponse implements ClientHttpResponse {
        private final ClientHttpResponse delegate;
        private final byte[] body;

        ReplayedResponse(ClientHttpResponse delegate, byte[] body) {
            this.delegate = delegate;
            this.body = body;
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
            return new ByteArrayInputStream(body);
        }

        @Override
        public void close() {
            delegate.close();
        }
    }
}
