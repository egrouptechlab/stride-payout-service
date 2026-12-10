package com.stride.shared.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

class HttpPayloadLoggingFilterTest {
    private final HttpPayloadLoggingFilter filter = new HttpPayloadLoggingFilter(false);

    private boolean shouldNotFilter(String servletPath) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getServletPath()).thenReturn(servletPath);
        return filter.shouldNotFilter(request);
    }

    @Test
    void actuatorHealthIsSkipped() {
        assertThat(shouldNotFilter("/actuator/health")).isTrue();
    }

    @Test
    void actuatorPrometheusIsSkipped() {
        assertThat(shouldNotFilter("/actuator/prometheus")).isTrue();
    }

    @Test
    void aPayoutRequestIsNotSkipped() {
        assertThat(shouldNotFilter("/payout")).isFalse();
    }

    @Test
    void anAuthPathIsStillSkipped() {
        assertThat(shouldNotFilter("/oauth/token")).isTrue();
    }

    @Test
    void anOpsPathIsSkipped() {
        assertThat(shouldNotFilter("/ops/payouts")).isTrue();
    }

    @Test
    void aConfigPathIsSkipped() {
        assertThat(shouldNotFilter("/config/merchants")).isTrue();
    }
}
