package com.stride.payout.provider.http;

import lombok.extern.slf4j.Slf4j;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.shared.util.FailureSummary;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Keeps provider access tokens in memory per source account and refreshes each one shortly before
 * it expires. A token is always obtained before a payout is submitted, so any failure here is
 * reported as {@link PreDispatchException} and the attempt can be retried.
 */
@Slf4j
public class AccessTokenCache {
    private static final Duration EXPIRY_MARGIN = Duration.ofSeconds(60);
    private final Clock clock;
    private final Map<String, CachedToken> tokens = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<String>> signIns = new ConcurrentHashMap<>();

    public AccessTokenCache(Clock clock) {
        this.clock = clock;
    }

    /**
     * Returns a cached token or signs in. Callers arriving while a sign-in is running share its
     * token or its failure instead of each trying in turn.
     */
    public String get(String account, Supplier<AccessToken> fetch) {
        CompletableFuture<String> mine = new CompletableFuture<>();
        CompletableFuture<String> running = signIns.putIfAbsent(account, mine);
        if (running != null) return await(running);
        try {
            String token = cachedOrSignedIn(account, fetch);
            mine.complete(token);
            return token;
        } catch (RuntimeException failure) {
            mine.completeExceptionally(failure);
            throw failure;
        } finally {
            signIns.remove(account, mine);
        }
    }

    private String await(CompletableFuture<String> running) {
        try {
            return running.join();
        } catch (CompletionException failure) {
            throw (RuntimeException) failure.getCause();
        }
    }

    private String cachedOrSignedIn(String account, Supplier<AccessToken> fetch) {
        CachedToken cached = tokens.get(account);
        Instant now = clock.instant();
        if (cached != null && cached.getRefreshAt().isAfter(now)) return cached.getValue();
        AccessToken issued = request(account, fetch);
        tokens.put(account, new CachedToken(issued.getValue(), now.plus(issued.getLifetime()).minus(EXPIRY_MARGIN)));
        return issued.getValue();
    }

    /** Forgets a token the provider has refused, so the next call signs in again. */
    public void evict(String account) {
        if (tokens.remove(account) != null) {
            log.warn("[ProviderToken][Evicted] Provider refused the cached access token; a new one will be "
                    + "requested next time. account={}",
                    masked(account));
        }
    }

    private AccessToken request(String account, Supplier<AccessToken> fetch) {
        AccessToken issued;
        try {
            issued = fetch.get();
        } catch (RuntimeException failure) {
            log.warn("[ProviderToken][SignInFailed] Could not sign in to the provider, so nothing was sent. "
                    + "Check consumer key, secret, base URL and provider availability. account={}, failure={}",
                    masked(account), FailureSummary.of(failure));
            throw new PreDispatchException(failure);
        }
        if (issued == null || issued.getValue() == null || issued.getValue().isBlank()) {
            log.warn("[ProviderToken][SignInFailed] Provider answered the sign-in without an access token, so "
                    + "nothing was sent. Check the credentials. account={}",
                    masked(account));
            throw new PreDispatchException(new IllegalStateException("provider sign-in returned no access token"));
        }
        log.info("[ProviderToken][Issued] account={}, lifetimeSeconds={}",
                masked(account), issued.getLifetime().toSeconds());
        return issued;
    }

    /** Only the last four characters of a source account identify it in logs. */
    private String masked(String account) {
        return account == null || account.length() <= 4 ? "****" : "****" + account.substring(account.length() - 4);
    }

    @Getter
    @RequiredArgsConstructor
    private static final class CachedToken {
        private final String value;
        private final Instant refreshAt;
    }
}
