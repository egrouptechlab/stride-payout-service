package com.stride.shared.config.security;

import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/**
 * Finance calling {@code /payout} with its service token and no merchant identity headers: a
 * system payout, resolved to the system merchant rather than to a caller's organisation. It
 * carries no authorities and no {@code TokenClaims}, so nothing that reads a merchant's claims
 * can mistake it for one.
 */
public class FinanceSystemAuthentication extends AbstractAuthenticationToken {

    public FinanceSystemAuthentication() {
        super(List.of());
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public Object getPrincipal() {
        return "finance";
    }
}
