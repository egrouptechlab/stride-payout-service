package com.stride.shared.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class HeaderAuthFilterTest {
    private final HeaderAuthFilter filter = new HeaderAuthFilter(mock(SignedGrantsVerifier.class), new HeaderAuthConfig());

    private boolean shouldNotFilter(String path) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getServletPath()).thenReturn(path);
        return filter.shouldNotFilter(request);
    }

    private boolean shouldNotFilter(String path, String userId, String roles) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getServletPath()).thenReturn(path);
        when(request.getHeader("X-User-Id")).thenReturn(userId);
        when(request.getHeader("X-User-Roles")).thenReturn(roles);
        return filter.shouldNotFilter(request);
    }

    @Test
    void daraJaReversalCallbacksAreUnauthenticatedLikeTheB2cOnes() {
        assertThat(shouldNotFilter("/callbacks/safke/reversal/confirmation")).isTrue();
        assertThat(shouldNotFilter("/callbacks/safke/b2c/confirmation")).isTrue();
    }

    @Test
    void anOrdinaryPayoutRouteStillRequiresAuthentication() {
        assertThat(shouldNotFilter("/payout", "7", "ROLE_X")).isFalse();
    }

    @Test
    void theIdentityMerchantSyncPathIsLeftToItsOwnServiceTokenFilter() {
        assertThat(shouldNotFilter("/internal/identity/merchants/99")).isTrue();
    }

    @Nested
    @DisplayName("A /payout call with no identity headers is Finance's system call and skips this filter; anything else still needs them")
    class FinanceSystemCalls {
        @Test
        void payoutPathWithNoIdentityHeadersIsNotFiltered() {
            assertThat(shouldNotFilter("/payout/quote", null, null)).isTrue();
            assertThat(shouldNotFilter("/payout", null, null)).isTrue();
        }

        @Test
        void payoutPathWithOnlyOneIdentityHeaderIsStillFiltered() {
            assertThat(shouldNotFilter("/payout/quote", "7", null)).isFalse();
            assertThat(shouldNotFilter("/payout/quote", null, "ROLE_X")).isFalse();
        }

        @Test
        void aNonPayoutPathWithNoIdentityHeadersIsStillFiltered() {
            assertThat(shouldNotFilter("/something/else", null, null)).isFalse();
        }
    }
}
