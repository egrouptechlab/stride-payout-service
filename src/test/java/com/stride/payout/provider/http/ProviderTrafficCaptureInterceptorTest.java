package com.stride.payout.provider.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.shared.util.LogContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;

class ProviderTrafficCaptureInterceptorTest {
    private final ProviderOutboundCallRecorder recorder = mock(ProviderOutboundCallRecorder.class);
    private final HttpRequest request = mock(HttpRequest.class);
    private final ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void recordsARequestAndItsResponseWithThePayoutIdFromMdc() throws IOException {
        MDC.put(LogContext.PAYOUT_ID, "7");
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(request.getMethod()).thenReturn(HttpMethod.POST);
        var response = fakeResponse(200, "{\"ok\":true}");
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenReturn(response);

        var result = interceptor.intercept(request, "{\"req\":1}".getBytes(), execution);

        assertThat(result.getBody().readAllBytes()).isEqualTo("{\"ok\":true}".getBytes());
        verify(recorder).record("daraja-b2c", "Daraja B2C call", 7L, "{\"req\":1}", 200, "{\"ok\":true}");
    }

    @Test
    void recordsWithNoPayoutIdWhenMdcHasNoneSet() throws IOException {
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(request.getMethod()).thenReturn(HttpMethod.POST);
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenReturn(fakeResponse(200, "{\"ok\":true}"));

        interceptor.intercept(request, "{\"req\":1}".getBytes(), execution);

        verify(recorder).record("daraja-b2c", "Daraja B2C call", null, "{\"req\":1}", 200, "{\"ok\":true}");
    }

    @Test
    void recordsATransportFailureBeforeRethrowingIt() throws IOException {
        MDC.put(LogContext.PAYOUT_ID, "7");
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenThrow(new IOException("timeout"));

        assertThatThrownBy(() -> interceptor.intercept(request, "{\"req\":1}".getBytes(), execution))
                .isInstanceOf(IOException.class);
        verify(recorder).record("daraja-b2c", "Daraja B2C call", 7L, "{\"req\":1}", null, null);
    }

    @Test
    void returnsTheRealResponseEvenWhenRecorderRecordItselfThrows() throws IOException {
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(request.getMethod()).thenReturn(HttpMethod.POST);
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenReturn(fakeResponse(200, "{\"ok\":true}"));
        doThrow(new RuntimeException("recorder bug")).when(recorder).record(any(), any(), any(), any(), any(), any());

        var result = interceptor.intercept(request, "{\"req\":1}".getBytes(), execution);

        assertThat(result.getBody().readAllBytes()).isEqualTo("{\"ok\":true}".getBytes());
    }

    @Test
    void skipsCaptureEntirelyForAClientDedicatedToTokenExchangeWithNoRecorder() throws IOException {
        var interceptor = new ProviderTrafficCaptureInterceptor("imbank", null, "I&M OAuth token", Map.of(), null);
        when(request.getURI()).thenReturn(URI.create("https://imbank.example/KEOAuthTokenService/1.0/GetToken"));
        when(execution.execute(request, "creds".getBytes())).thenReturn(fakeResponse(200, "{}"));

        interceptor.intercept(request, "creds".getBytes(), execution);
        // no recorder to verify against; the absence of any NPE/interaction is the assertion
    }

    @Test
    void skipsTheOauthPath() throws IOException {
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", "/oauth/token", "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/oauth/token"));
        when(execution.execute(request, "creds".getBytes())).thenReturn(fakeResponse(200, "{}"));

        interceptor.intercept(request, "creds".getBytes(), execution);

        verifyNoInteractions(recorder);
    }

    private ClientHttpResponse fakeResponse(int status, String body) {
        return new ClientHttpResponse() {
            @Override
            public HttpStatusCode getStatusCode() {
                return HttpStatusCode.valueOf(status);
            }

            @Override
            public String getStatusText() {
                return "";
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }

            @Override
            public java.io.InputStream getBody() {
                return new ByteArrayInputStream(body.getBytes());
            }

            @Override
            public void close() {
            }
        };
    }
}
