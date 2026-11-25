package com.stride.shared.config.security;

import com.stride.shared.dto.RoleGrant;
import com.stride.shared.dto.TokenClaims;
import com.stride.shared.util.JsonUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Builds the security context from Nginx-injected {@code X-User-*} headers. The deployment must
 * prevent direct access and ensure Nginx overwrites caller-supplied identity headers.
 * Missing or unparseable required claims are rejected.
 *
 * <p>When present, {@code X-User-Grants-Signed} supplies verified grants instead of the plain
 * grants JSON; verification failure never falls back to unsigned grants. User ID and roles
 * still come from the trusted proxy headers.</p>
 */
@Slf4j
@Component
public class HeaderAuthFilter extends OncePerRequestFilter {

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final String SIGNED_GRANTS_HEADER = "X-User-Grants-Signed";

    private final SignedGrantsVerifier signedGrantsVerifier;

    public HeaderAuthFilter(SignedGrantsVerifier signedGrantsVerifier) {
        this.signedGrantsVerifier = signedGrantsVerifier;
    }

    /**
     * Leaves public routes unfiltered and dashboard authentication to {@link DashboardApiKeyFilter}.
     */
    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        final String path = request.getServletPath();
        return Arrays.stream(SecurityConfig.UNAUTHENTICATED_PATHS).anyMatch(pattern -> PATH_MATCHER.match(pattern, path))
                || Arrays.stream(SecurityConfig.DASHBOARD_PATHS).anyMatch(pattern -> PATH_MATCHER.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws IOException, ServletException {

        Optional<TokenClaims> claims = extractClaims(request);

        if (claims.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        setSecurityContext(claims.get());

        filterChain.doFilter(request, response);
    }

    /**
     * Requires user ID, roles and grants headers, even when signed grants are supplied.
     * Member ID is optional for staff and other non-group users.
     */
    private Optional<TokenClaims> extractClaims(HttpServletRequest request) {
        ProxyHeaders headers = readProxyHeaders(request);
        if (!headers.hasRequiredValues()) {
            logMissingRequiredHeaders(request, headers);
            return Optional.empty();
        }

        Optional<TokenClaims> grantsClaims = parseGrants(headers);
        if (grantsClaims.isEmpty()) {
            logInvalidGrants(request, headers);
            return Optional.empty();
        }

        return Optional.of(buildClaims(headers, grantsClaims.get(), request));
    }

    private ProxyHeaders readProxyHeaders(HttpServletRequest request) {
        return new ProxyHeaders(
                request.getHeader("X-User-Id"),
                request.getHeader("X-User-Roles"),
                request.getHeader("X-User-Grants"),
                request.getHeader(SIGNED_GRANTS_HEADER));
    }

    private Optional<TokenClaims> parseGrants(ProxyHeaders headers) {
        // A bad signed header must not let the caller downgrade to unsigned grants.
        return headers.signedGrants() != null
                ? signedGrantsVerifier.verify(headers.signedGrants())
                : JsonUtils.fromJson(headers.grantsJson(), TokenClaims.class);
    }

    private TokenClaims buildClaims(ProxyHeaders headers, TokenClaims grantClaims, HttpServletRequest request) {
        List<String> roles = List.of(headers.roles().split(","));

        log.info("[AUTH][HeaderClaims] extracted claims: userId={}, memberId={}, rolesCount={}, method={}, uri={}",
                headers.userId(),
                grantClaims.getMemberId(),
                roles.size(),
                request.getMethod(),
                request.getRequestURI());

        return TokenClaims.builder()
                .userId(Integer.valueOf(headers.userId()))
                .memberId(grantClaims.getMemberId())
                .organisationId(grantClaims.getOrganisationId())
                .roles(roles)
                .roleGrants(grantClaims.getRoleGrants())
                .build();
    }

    private void logMissingRequiredHeaders(HttpServletRequest request, ProxyHeaders headers) {
        log.error("[AUTH][HeaderClaims] Request refused with 401: the proxy did not send all identity "
                + "headers. method={}, uri={}, hasUserId={}, hasRoles={}, hasGrants={}",
                request.getMethod(), request.getRequestURI(),
                headers.userId() != null, headers.roles() != null, headers.grantsJson() != null);
    }

    private void logInvalidGrants(HttpServletRequest request, ProxyHeaders headers) {
        log.error("[AUTH][HeaderClaims] Request refused with 401: could not read or verify the {} header. "
                + "method={}, uri={}",
                headers.signedGrants() != null ? SIGNED_GRANTS_HEADER : "X-User-Grants",
                request.getMethod(), request.getRequestURI());
    }

    private record ProxyHeaders(String userId, String roles, String grantsJson, String signedGrants) {
        private boolean hasRequiredValues() {
            return userId != null && roles != null && grantsJson != null;
        }
    }

    /**
     * Preserves upstream authority names; roles used with {@code hasRole()} must already
     * have the {@code ROLE_} prefix.
     */
    private void setSecurityContext(TokenClaims claims) {
        if (claims.getRoles() == null || claims.getRoles().isEmpty()) {
            log.error("[AUTH][SecurityContext] Caller has no roles, so they are not signed in; check the roles "
                    + "sent by the proxy. userId={}, memberId={}",
                    claims.getUserId(), claims.getMemberId());
            return;
        }

        List<SimpleGrantedAuthority> authorities = claims.getRoles().stream()
                .map(String::trim)
                .map(SimpleGrantedAuthority::new)
                .toList();

        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(claims.getUserId(), null, authorities);
        auth.setDetails(claims);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
