package com.stride.shared.config.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Authenticates the internal Identity merchant-sync endpoint with its dedicated service token. */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdentityServiceTokenFilter extends OncePerRequestFilter {
    static final String TOKEN_HEADER = "X-Identity-Service-Token";
    static final String SYNC_PATH = "/internal/identity/merchants/**";
    static final String REFERENCE_PATH = "/internal/identity/reference/**";

    private final IdentityServiceTokenConfig config;

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !SecurityConfig.PATH_MATCHER.match(SYNC_PATH, request.getServletPath())
                && !SecurityConfig.PATH_MATCHER.match(REFERENCE_PATH, request.getServletPath());
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws IOException, ServletException {
        String provided = request.getHeader(TOKEN_HEADER);
        if (!isValid(provided)) {
            String expected = config.getSyncToken();
            log.warn("[AUTH][Identity] Request refused with 401: missing or wrong {}. method={}, uri={}, tokenPresent={}, tokenConfigured={}",
                    TOKEN_HEADER, request.getMethod(), request.getRequestURI(), provided != null,
                    expected != null && !expected.isBlank());
            AuthFailureResponses.write(response, "Missing or invalid X-Identity-Service-Token.");
            return;
        }

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "identity-service", null, List.of(new SimpleGrantedAuthority("ROLE_IDENTITY_SERVICE"))));
        filterChain.doFilter(request, response);
    }

    private boolean isValid(String provided) {
        String expected = config.getSyncToken();
        return !expected.isBlank() && ConstantTimeTokens.match(provided, expected);
    }
}
