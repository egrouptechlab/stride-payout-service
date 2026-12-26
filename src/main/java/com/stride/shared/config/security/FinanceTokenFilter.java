package com.stride.shared.config.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets only Finance through, with no merchant headers required, to the two writes that trust its
 * own minted data: {@code POST /payout} carries the {@code payoutId} and quoted charges Finance
 * minted after it reserved the funds, and {@code POST /payout/quote} prices the same request, so a
 * caller that is not Finance must never reach either, whatever merchant headers it carries.
 *
 * <p>{@code GET /payout/{payoutId}} is let through the same way, but only when Finance's token is
 * actually sent: Finance also uses it to check a system-merchant payout (one it forwarded with no
 * merchant attached) it cannot otherwise look up. Every other read under {@code /payout} is a
 * merchant looking up their own data - {@code GET /payout}, {@code /accounts}, {@code /attempts},
 * {@code /charges}, {@code /callbacks} - and needs no token at all; this filter leaves those to
 * {@link HeaderAuthFilter}'s merchant headers entirely, token or not.
 *
 * <p>The token is compared in constant time. A blank configured token rejects every caller. On a
 * write, a missing or wrong token is refused outright; on the single-payout read, a missing token
 * simply defers to {@link HeaderAuthFilter} and a wrong one is still refused. Every refusal here
 * answers 401 itself and logs the path and whether a token was present, never its value.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FinanceTokenFilter extends OncePerRequestFilter {
    static final String TOKEN_HEADER = "X-Payout-Service-Token";
    static final String USER_ID_HEADER = "X-User-Id";
    static final String ROLES_HEADER = "X-User-Roles";
    static final String REJECTED_HEADER = "X-Payout-Service-Auth";

    private final FinanceTokenConfig config;

    /**
     * True for a route Finance may authenticate on without merchant headers: its two writes
     * (always, regardless of whether a token was actually sent - a write with no token is still
     * refused by this filter rather than left to {@link HeaderAuthFilter}), and its single-payout
     * read, but only once the token header is actually present (a bare GET of one payout with no
     * token at all is an ordinary merchant read, left untouched). Used here and by
     * {@link HeaderAuthFilter} to recognise a call Finance already authenticated with no merchant
     * headers, so it is not re-rejected for lacking them.
     */
    static boolean mayActForFinance(HttpServletRequest request) {
        String path = request.getServletPath();
        return switch (request.getMethod()) {
            case "POST" -> isWritePath(path);
            case "GET" -> isSinglePayoutPath(path) && request.getHeader(TOKEN_HEADER) != null;
            default -> false;
        };
    }

    private static boolean isWritePath(String path) {
        return path.equals("/payout") || path.equals("/payout/quote");
    }

    /** {@code /payout/{payoutId}} only: not the static one-segment {@code quote} or {@code accounts}. */
    private static boolean isSinglePayoutPath(String path) {
        if (!path.startsWith("/payout/")) return false;
        String rest = path.substring("/payout/".length());
        return !rest.isEmpty() && !rest.contains("/") && !rest.equals("quote") && !rest.equals("accounts");
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !mayActForFinance(request);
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
        return !config.getToken().isBlank() && ConstantTimeTokens.match(provided, config.getToken());
    }
}
