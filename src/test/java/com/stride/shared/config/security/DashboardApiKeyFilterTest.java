package com.stride.shared.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class DashboardApiKeyFilterTest {
    private final DashboardConfig config = new DashboardConfig();

    {
        config.setApiKey("secret");
    }

    private final DashboardApiKeyFilter filter = new DashboardApiKeyFilter(config);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesOpsReconciliationRoutesWithValidApiKey() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/ops/payouts/unknown");
        request.setServletPath("/v1/ops/payouts/unknown");
        request.addHeader("X-Dashboard-Api-Key", "secret");
        HttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        verify(chain).doFilter((HttpServletRequest) request, response);
    }
}
