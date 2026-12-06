package com.stride.shared.config.security;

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
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates the dashboard routes ({@link SecurityConfig#DASHBOARD_PATHS}: configuration and
 * ops reconciliation) with {@code X-Dashboard-Api-Key} instead of
 * user claims. A valid key establishes the shared {@code dashboard} principal with
 * {@code ROLE_DASHBOARD}; these requests have no per-user identity.
 *
 * <p>A missing or wrong key is answered here with a {@code 401} envelope ({@code errorCode
 * UNAUTHORIZED}) saying which, and logged at {@code WARN}. Neither the response nor the log ever
 * contains a key, sent or configured.</p>
 */
@Slf4j
@Component
public class DashboardApiKeyFilter extends OncePerRequestFilter {

    static final String MISSING_KEY_MESSAGE = "Missing X-Dashboard-Api-Key header.";
    static final String INVALID_KEY_MESSAGE = "Invalid X-Dashboard-Api-Key.";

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

        String rejection = providedKey == null ? MISSING_KEY_MESSAGE
                : constantTimeEquals(providedKey, expectedApiKey) ? null : INVALID_KEY_MESSAGE;
        if (rejection != null) {
            log.warn("[AUTH][Dashboard] request rejected, 401: reason=\"{}\", method={}, uri={}",
                    rejection, request.getMethod(), request.getRequestURI());
            AuthFailureResponses.write(response, rejection);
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
