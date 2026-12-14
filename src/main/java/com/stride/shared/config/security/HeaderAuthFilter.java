package com.stride.shared.config.security;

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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import lombok.Value;
import lombok.AllArgsConstructor;

/**
 * Builds the security context from Nginx-injected {@code X-User-*} headers. The deployment must
 * prevent direct access and ensure Nginx overwrites caller-supplied identity headers.
 *
 * <p>Every rejection is answered here with a {@code 401} envelope ({@code errorCode
 * UNAUTHORIZED}) whose message names the header at fault, and logged once at {@code WARN} with
 * that same reason. Nothing is guessed: a missing, non-numeric, empty or unparseable header is
 * refused, never defaulted.</p>
 *
 * <p>When present, {@code X-User-Grants-Signed} supplies verified grants instead of the plain
 * grants JSON; verification failure never falls back to unsigned grants. User ID and roles
 * still come from the trusted proxy headers.</p>
 *
 * <p>{@code app.auth.headers.require-grants} (default {@code true}) is a local-testing escape
 * hatch: set it {@code false} to call this service without an X-User-Grants header at all. It
 * never relaxes the User ID/Roles headers, and has no effect once a grants header is actually
 * sent - a grants header that is sent but unusable is always rejected.</p>
 *
 * <p>{@code app.auth.headers.require-signed-grants} (default {@code false}) is a security
 * hardening switch: once {@code true}, a plain X-User-Grants header is never trusted for claims -
 * only a verified X-User-Grants-Signed counts. See {@link HeaderAuthConfig} before enabling it;
 * identity-service does not sign grants yet.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeaderAuthFilter extends OncePerRequestFilter {

    static final String MISSING_IDENTITY_MESSAGE = "Missing X-User-Id or X-User-Roles header.";
    static final String INVALID_USER_ID_MESSAGE = "X-User-Id must be a number.";
    static final String NO_ROLES_MESSAGE = "X-User-Roles has no roles.";
    static final String MISSING_GRANTS_MESSAGE = "Missing X-User-Grants header.";
    static final String MISSING_SIGNED_GRANTS_MESSAGE = "Missing X-User-Grants-Signed header.";
    static final String INVALID_GRANTS_MESSAGE = "X-User-Grants is empty or not valid JSON.";
    static final String SIGNED_GRANTS_REQUIRED_MESSAGE =
            "X-User-Grants-Signed is required; X-User-Grants is not accepted.";
    static final String UNVERIFIED_SIGNED_GRANTS_MESSAGE = "X-User-Grants-Signed could not be verified.";

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String ROLES_HEADER = "X-User-Roles";
    private static final String GRANTS_HEADER = "X-User-Grants";
    private static final String SIGNED_GRANTS_HEADER = "X-User-Grants-Signed";

    private final SignedGrantsVerifier signedGrantsVerifier;
    private final HeaderAuthConfig config;

    /** Either the caller's claims or the reason they were refused, never both. */
    @Value
    @AllArgsConstructor
    private static class ClaimsResolution {
        TokenClaims claims;
        String rejection;

        static ClaimsResolution accepted(TokenClaims claims) {
            return new ClaimsResolution(claims, null);
        }

        static ClaimsResolution rejected(String rejection) {
            return new ClaimsResolution(null, rejection);
        }
    }

    /** Leaves public, dashboard, Finance-system and Identity service-token routes to their own auth. */
    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        final String path = request.getServletPath();
        return Arrays.stream(SecurityConfig.UNAUTHENTICATED_PATHS).anyMatch(pattern -> SecurityConfig.PATH_MATCHER.match(pattern, path))
                || Arrays.stream(SecurityConfig.DASHBOARD_PATHS).anyMatch(pattern -> SecurityConfig.PATH_MATCHER.match(pattern, path))
                || SecurityConfig.PATH_MATCHER.match(IdentityServiceTokenFilter.SYNC_PATH, path)
                || SecurityConfig.PATH_MATCHER.match(IdentityServiceTokenFilter.REFERENCE_PATH, path)
                || isFinanceSystemCall(request, path);
    }

    /**
     * A {@code /payout} call carrying neither identity header is Finance acting for the platform;
     * {@link FinanceTokenFilter} has already verified its token and set its authentication. A call
     * with only one of the two headers is still filtered, and refused here as before.
     */
    private static boolean isFinanceSystemCall(HttpServletRequest request, String path) {
        return Arrays.stream(FinanceTokenFilter.PROTECTED_PATHS).anyMatch(pattern -> SecurityConfig.PATH_MATCHER.match(pattern, path))
                && request.getHeader(USER_ID_HEADER) == null && request.getHeader(ROLES_HEADER) == null;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws IOException, ServletException {

        ClaimsResolution resolution = extractClaims(request);

        if (resolution.getRejection() != null) {
            log.warn("[AUTH][HeaderClaims] request rejected, 401: reason=\"{}\", method={}, uri={}",
                    resolution.getRejection(), request.getMethod(), request.getRequestURI());
            AuthFailureResponses.write(response, resolution.getRejection());
            return;
        }

        setSecurityContext(resolution.getClaims());

        filterChain.doFilter(request, response);
    }

    /**
     * User ID and roles are always required and must be usable as sent; grants resolution is
     * delegated to {@link #resolveGrants}, which is where {@code require-grants}/
     * {@code require-signed-grants} actually apply.
     */
    private ClaimsResolution extractClaims(HttpServletRequest request) {
        final String userIdHeader = request.getHeader(USER_ID_HEADER);
        final String rolesHeader = request.getHeader(ROLES_HEADER);

        if (userIdHeader == null || rolesHeader == null) {
            return ClaimsResolution.rejected(MISSING_IDENTITY_MESSAGE);
        }

        Integer userId = parseUserId(userIdHeader);
        if (userId == null) {
            return ClaimsResolution.rejected(INVALID_USER_ID_MESSAGE);
        }

        List<String> roles = Arrays.stream(rolesHeader.split(","))
                .map(String::strip)
                .filter(role -> !role.isEmpty())
                .toList();
        if (roles.isEmpty()) {
            return ClaimsResolution.rejected(NO_ROLES_MESSAGE);
        }

        ClaimsResolution grants = resolveGrants(request.getHeader(GRANTS_HEADER), request.getHeader(SIGNED_GRANTS_HEADER));
        if (grants.getRejection() != null) {
            return grants;
        }

        log.info("[AUTH][HeaderClaims] extracted claims: userId={}, organisationId={}, rolesCount={}, method={}, uri={}",
                userId, grants.getClaims().getOrganisationId(), roles.size(), request.getMethod(), request.getRequestURI());

        return ClaimsResolution.accepted(TokenClaims.builder()
                .userId(userId)
                .organisationId(grants.getClaims().getOrganisationId())
                .roles(roles)
                .roleGrants(grants.getClaims().getRoleGrants())
                .build());
    }

    private static Integer parseUserId(String value) {
        try {
            return Integer.valueOf(value.strip());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /**
     * Signed grants, when present, are always verified and always win - a bad signature never
     * falls back to the plain header. Once {@code requireSignedGrants} is on, the plain header is
     * never trusted for claims at all. A grants header that is sent must be usable;
     * {@code requireGrants} is only consulted when no usable grants header was sent, and off means
     * proceed with no grants instead of rejecting (local testing only).
     */
    private ClaimsResolution resolveGrants(String grantsJson, String signedGrants) {
        if (signedGrants != null) {
            return signedGrantsVerifier.verify(signedGrants)
                    .map(ClaimsResolution::accepted)
                    .orElseGet(() -> ClaimsResolution.rejected(UNVERIFIED_SIGNED_GRANTS_MESSAGE));
        }
        if (grantsJson != null && config.isRequireSignedGrants()) {
            if (config.isRequireGrants()) {
                return ClaimsResolution.rejected(SIGNED_GRANTS_REQUIRED_MESSAGE);
            }
            log.warn("[AUTH][HeaderClaims] plain X-User-Grants ignored, signed grants required; proceeding without grants");
            return ClaimsResolution.accepted(new TokenClaims());
        }
        if (grantsJson != null) {
            Optional<TokenClaims> parsed = JsonUtils.fromJson(grantsJson, TokenClaims.class);
            return parsed.map(ClaimsResolution::accepted)
                    .orElseGet(() -> ClaimsResolution.rejected(INVALID_GRANTS_MESSAGE));
        }
        if (config.isRequireGrants()) {
            return ClaimsResolution.rejected(
                    config.isRequireSignedGrants() ? MISSING_SIGNED_GRANTS_MESSAGE : MISSING_GRANTS_MESSAGE);
        }
        log.warn("[AUTH][HeaderClaims] no grants header sent and none required; proceeding without grants");
        return ClaimsResolution.accepted(new TokenClaims());
    }

    /**
     * Preserves upstream authority names; roles used with {@code hasRole()} must already
     * have the {@code ROLE_} prefix. Roles are known to be non-empty here.
     */
    private void setSecurityContext(TokenClaims claims) {
        List<SimpleGrantedAuthority> authorities = claims.getRoles().stream()
                .map(SimpleGrantedAuthority::new)
                .toList();

        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(claims.getUserId(), null, authorities);
        auth.setDetails(claims);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
