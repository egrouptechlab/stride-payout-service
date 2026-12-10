package com.stride.shared.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class IdentityServiceTokenFilterTest {
    private static final String TOKEN = "identity-secret";

    private final IdentityServiceTokenConfig config = new IdentityServiceTokenConfig();
    private final IdentityServiceTokenFilter filter = new IdentityServiceTokenFilter(config);
    private final FilterChain chain = mock(FilterChain.class);

    IdentityServiceTokenFilterTest() {
        config.setSyncToken(TOKEN);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void validTokenAuthenticatesIdentityAndContinues() throws Exception {
        MockHttpServletRequest request = request(TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("identity-service");
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_IDENTITY_SERVICE");
        verify(chain).doFilter(request, response);
    }

    @Test
    void invalidTokenIsRejectedWithoutContinuing() throws Exception {
        MockHttpServletRequest request = request("wrong-secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("X-Identity-Service-Token");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void missingTokenIsRejectedWithoutContinuing() throws Exception {
        MockHttpServletRequest request = request(null);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        verify(chain, never()).doFilter(any(), any());
    }

    private MockHttpServletRequest request(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest(
                "PUT", "/internal/identity/merchants/99");
        request.setServletPath("/internal/identity/merchants/99");
        if (token != null) {
            request.addHeader(IdentityServiceTokenFilter.TOKEN_HEADER, token);
        }
        return request;
    }
}
