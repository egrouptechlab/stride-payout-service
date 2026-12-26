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
        return shouldNotFilter(path, "GET", userId, roles, null);
    }

    private boolean shouldNotFilter(String path, String method, String userId, String roles, String financeToken) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getServletPath()).thenReturn(path);
        when(request.getMethod()).thenReturn(method);
        when(request.getHeader("X-User-Id")).thenReturn(userId);
        when(request.getHeader("X-User-Roles")).thenReturn(roles);
        when(request.getHeader("X-Payout-Service-Token")).thenReturn(financeToken);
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
    @DisplayName("A write Finance authenticated with no identity headers skips this filter; anything else still needs them")
    class FinanceSystemCalls {
        @Test
        void payoutWritePathWithNoIdentityHeadersIsNotFiltered() {
            assertThat(shouldNotFilter("/payout/quote", "POST", null, null, "finance-token")).isTrue();
            assertThat(shouldNotFilter("/payout", "POST", null, null, "finance-token")).isTrue();
        }

        @Test
        void payoutWritePathWithOnlyOneIdentityHeaderIsStillFiltered() {
            assertThat(shouldNotFilter("/payout/quote", "POST", "7", null, "finance-token")).isFalse();
            assertThat(shouldNotFilter("/payout/quote", "POST", null, "ROLE_X", "finance-token")).isFalse();
        }

        @Test
        void aNonPayoutPathWithNoIdentityHeadersIsStillFiltered() {
            assertThat(shouldNotFilter("/something/else", null, null)).isFalse();
        }
    }

    @Nested
    @DisplayName("The single-payout read defers only when Finance's token is actually sent; every other payout read never defers")
    class SinglePayoutRead {
        @Test
        void withFinanceTokenAndNoIdentityHeadersIsNotFiltered() {
            assertThat(shouldNotFilter("/payout/9b1f", "GET", null, null, "finance-token")).isTrue();
        }

        @Test
        void withNoTokenAtAllIsStillFilteredAsAnOrdinaryMerchantRead() {
            assertThat(shouldNotFilter("/payout/9b1f", "GET", null, null, null)).isFalse();
        }

        @Test
        void listAccountsAndOtherPayoutReadsNeverDeferEvenWithNoHeadersOrToken() {
            assertThat(shouldNotFilter("/payout", "GET", null, null, "finance-token")).isFalse();
            assertThat(shouldNotFilter("/payout/accounts", "GET", null, null, "finance-token")).isFalse();
            assertThat(shouldNotFilter("/payout/9b1f/charges", "GET", null, null, "finance-token")).isFalse();
        }
    }
}
