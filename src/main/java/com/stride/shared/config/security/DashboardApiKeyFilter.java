package com.stride.shared.config.security;

import lombok.extern.slf4j.Slf4j;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import lombok.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates dashboard configuration and ops reconciliation routes ({@link
 * SecurityConfig#DASHBOARD_PATHS}) with {@code X-Dashboard-Api-Key} instead of user claims. A
 * valid key establishes the shared {@code dashboard} principal with {@code ROLE_DASHBOARD}; these
 * requests have no per-user identity.
 */
@Component
@Slf4j
public class DashboardApiKeyFilter extends OncePerRequestFilter {

    private static final String API_KEY_HEADER = "X-Dashboard-Api-Key";
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final String expectedApiKey;

    public DashboardApiKeyFilter(DashboardConfig properties) {
        this.expectedApiKey = properties.getApiKey();
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getServletPath();
        return Arrays.stream(SecurityConfig.DASHBOARD_PATHS).noneMatch(pattern -> PATH_MATCHER.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                     @NonNull FilterChain filterChain) throws IOException, ServletException {
        String providedKey = request.getHeader(API_KEY_HEADER);

        if (providedKey == null || !constantTimeEquals(providedKey, expectedApiKey)) {
            log.warn("[AUTH][Dashboard] Request refused with 401: missing or wrong X-Dashboard-Api-Key. "
                    + "method={}, uri={}, keyPresent={}",
                    request.getMethod(), request.getRequestURI(), providedKey != null);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "dashboard", null, List.of(new SimpleGrantedAuthority("ROLE_DASHBOARD"))));

        filterChain.doFilter(request, response);
        logChange(request, response);
    }

    /** Records every configuration change attempt with its result; reads are not logged. */
    private void logChange(HttpServletRequest request, HttpServletResponse response) {
        if (!"GET".equals(request.getMethod())) {
            log.info("[Dashboard][Change] method={}, uri={}, status={}",
                    request.getMethod(), request.getRequestURI(), response.getStatus());
        }
    }

    private boolean constantTimeEquals(String provided, String expected) {
        return MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8));
    }
}
