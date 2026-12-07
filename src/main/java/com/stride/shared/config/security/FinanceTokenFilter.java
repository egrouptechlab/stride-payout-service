package com.stride.shared.config.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets only Finance through to {@code /payout} and {@code /payout/**}: the caller must present the
 * shared token in {@code X-Payout-Service-Token}. Payout trusts the {@code payoutId} and the quoted
 * charges on a create request as Finance's own, minted after it reserved the funds, so a caller that is
 * not Finance must never reach those routes, whatever merchant headers it carries. Merchant identity is
 * still established separately by {@link HeaderAuthFilter}; this is an additional gate, not a replacement.
 *
 * <p>The token is compared in constant time. A blank configured token rejects every caller. On failure
 * the filter answers 401 itself and logs the path and whether a token was present, never its value.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FinanceTokenFilter extends OncePerRequestFilter {
    static final String TOKEN_HEADER = "X-Payout-Service-Token";
    static final String USER_ID_HEADER = "X-User-Id";
    static final String ROLES_HEADER = "X-User-Roles";
    static final String REJECTED_HEADER = "X-Payout-Service-Auth";
    static final String[] PROTECTED_PATHS = {"/payout", "/payout/**"};

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final FinanceTokenConfig config;

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getServletPath();
        return Arrays.stream(PROTECTED_PATHS).noneMatch(pattern -> PATH_MATCHER.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws IOException, ServletException {
        String provided = request.getHeader(TOKEN_HEADER);
        if (!isValid(provided)) {
            log.warn("[AUTH][Finance] Request refused with 401: missing or wrong {}. method={}, uri={}, tokenPresent={}, tokenConfigured={}",
                    TOKEN_HEADER, request.getMethod(), request.getRequestURI(), provided != null, !config.getToken().isBlank());
            // The marker lets Finance tell this apart from a 401 about the merchant, which it passes on.
            response.setHeader(REJECTED_HEADER, "rejected");
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        if (request.getHeader(USER_ID_HEADER) == null && request.getHeader(ROLES_HEADER) == null) {
            // Finance acting for the platform, not for a merchant: HeaderAuthFilter stands aside for this call.
            SecurityContextHolder.getContext().setAuthentication(new FinanceSystemAuthentication());
        }
        filterChain.doFilter(request, response);
    }

    private boolean isValid(String provided) {
        return provided != null && !config.getToken().isBlank()
                && MessageDigest.isEqual(provided.getBytes(StandardCharsets.UTF_8),
                        config.getToken().getBytes(StandardCharsets.UTF_8));
    }
}
