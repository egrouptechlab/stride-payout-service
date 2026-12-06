package com.stride.shared.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

class HeaderAuthFilterTest {
    private final HeaderAuthFilter filter = new HeaderAuthFilter(mock(SignedGrantsVerifier.class), new HeaderAuthConfig());

    private boolean shouldNotFilter(String path) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getServletPath()).thenReturn(path);
        return filter.shouldNotFilter(request);
    }

    @Test
    void daraJaReversalCallbacksAreUnauthenticatedLikeTheB2cOnes() {
        assertThat(shouldNotFilter("/callbacks/safke/reversal/confirmation")).isTrue();
        assertThat(shouldNotFilter("/callbacks/safke/b2c/confirmation")).isTrue();
    }

    @Test
    void anOrdinaryPayoutRouteStillRequiresAuthentication() {
        assertThat(shouldNotFilter("/payout")).isFalse();
    }
}
