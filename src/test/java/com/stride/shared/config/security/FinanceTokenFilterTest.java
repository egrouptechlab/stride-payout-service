package com.stride.shared.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class FinanceTokenFilterTest {
    private static final String TOKEN = "finance-secret";

    private final FinanceTokenConfig config = new FinanceTokenConfig();
    private final FinanceTokenFilter filter = new FinanceTokenFilter(config);
    private final FilterChain chain = mock(FilterChain.class);
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    FinanceTokenFilterTest() {
        config.setToken(TOKEN);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest payoutRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/payout/quote");
        request.setServletPath("/payout/quote");
        if (token != null) {
            request.addHeader("X-Payout-Service-Token", token);
        }
        return request;
    }

    @Nested
    @DisplayName("A valid token with no merchant identity headers is Finance acting for the platform and is given the system identity")
    class SystemIdentity {
        @Test
        void validTokenAndNoIdentityHeadersSetsTheFinanceSystemAuthenticationAndContinues() throws Exception {
            MockHttpServletRequest request = payoutRequest(TOKEN);

            filter.doFilter(request, response, chain);

            assertThat(SecurityContextHolder.getContext().getAuthentication())
                    .isInstanceOf(FinanceSystemAuthentication.class);
            assertThat(SecurityContextHolder.getContext().getAuthentication().isAuthenticated()).isTrue();
            verify(chain).doFilter(request, response);
        }

        @Test
        void validTokenWithBothIdentityHeadersLeavesTheIdentityToTheMerchantFilter() throws Exception {
            MockHttpServletRequest request = payoutRequest(TOKEN);
            request.addHeader("X-User-Id", "7");
            request.addHeader("X-User-Roles", "ROLE_X");

            filter.doFilter(request, response, chain);

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
            verify(chain).doFilter(request, response);
        }
    }

    @Nested
    @DisplayName("A wrong or missing token is refused with 401 and the rejected marker, and the request goes no further")
    class RejectedCallers {
        @Test
        void wrongTokenIsRefused() throws Exception {
            filter.doFilter(payoutRequest("not-the-token"), response, chain);

            assertRefused();
        }

        @Test
        void missingTokenWithNoHeadersIsRefusedAndGrantsNoIdentity() throws Exception {
            filter.doFilter(payoutRequest(null), response, chain);

            assertRefused();
        }

        private void assertRefused() throws Exception {
            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getHeader("X-Payout-Service-Auth")).isEqualTo("rejected");
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
            verify(chain, never()).doFilter(any(), any());
        }
    }
}
