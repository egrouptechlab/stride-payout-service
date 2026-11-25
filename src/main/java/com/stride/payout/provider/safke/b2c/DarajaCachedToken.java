package com.stride.payout.provider.safke.b2c;

import java.time.Instant;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Cached Daraja OAuth credential with its provider expiry. Token contents are never included in
 * logs; the gateway uses expiry to avoid sending a payout with a stale access token.
 */
@Getter @RequiredArgsConstructor
class DarajaCachedToken {
    private final String value;
    private final Instant expiresAt;
    @Override public String toString() { return "DarajaCachedToken[redacted]"; }
}
