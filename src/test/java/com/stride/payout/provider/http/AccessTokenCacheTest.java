package com.stride.payout.provider.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.spi.PreDispatchException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AccessTokenCacheTest {
    private static final Instant START = Instant.parse("2026-11-25T12:00:00Z");

    private final Clock clock = mock(Clock.class);

    private final AtomicInteger fetches = new AtomicInteger();

    private final AccessTokenCache tokens = new AccessTokenCache(clock);

    private void at(long seconds) {
        when(clock.instant()).thenReturn(START.plusSeconds(seconds));
    }

    private String get(String account) {
        return tokens.get(account,
                () -> new AccessToken("token-" + fetches.incrementAndGet(), Duration.ofSeconds(600)));
    }

    @Nested
    @DisplayName("A provider token is reused per account until 60 seconds before it expires, and refetched after eviction")
    class Caching {
        @Test
        void reusesATokenUntilSixtySecondsBeforeExpiry() {
            at(0);
            assertThat(get("a")).isEqualTo("token-1");
            at(539);
            assertThat(get("a")).isEqualTo("token-1");
            at(540);
            assertThat(get("a")).isEqualTo("token-2");
        }

        @Test
        void keepsAccountsSeparateAndRefetchesAfterEviction() {
            at(0);
            assertThat(get("a")).isEqualTo("token-1");
            assertThat(get("b")).isEqualTo("token-2");
            tokens.evict("a");
            assertThat(get("a")).isEqualTo("token-3");
            assertThat(get("b")).isEqualTo("token-2");
        }
    }

    @Nested
    @DisplayName("A failed or empty sign-in is a pre-dispatch failure that is never cached, and callers waiting on the same sign-in share its one failure")
    class FailedSignIn {
        @Test
        void aFailedOrEmptyFetchMeansNothingWasSentAndIsNotCached() {
            at(0);
            assertThatThrownBy(() -> tokens.get("a", () -> { throw new IllegalStateException("down"); }))
                    .isInstanceOf(PreDispatchException.class);
            assertThatThrownBy(() -> tokens.get("a", () -> new AccessToken(" ", Duration.ofMinutes(10))))
                    .isInstanceOf(PreDispatchException.class);
            assertThat(get("a")).isEqualTo("token-1");
        }

        @Test
        void callersWaitingOnOneSignInShareItsFailure() throws Exception {
            at(0);
            var started = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                Supplier<AccessToken> failing = () -> {
                    fetches.incrementAndGet();
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException interrupted) {
                        throw new IllegalStateException(interrupted);
                    }
                    throw new IllegalStateException("sign-in down");
                };
                var first = executor.submit(() -> tokens.get("a", failing));
                assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> tokens.get("a", failing));
                Thread.sleep(200);
                release.countDown();
                assertThatThrownBy(first::get).hasCauseInstanceOf(PreDispatchException.class);
                assertThatThrownBy(second::get).hasCauseInstanceOf(PreDispatchException.class);
            }
            assertThat(fetches.get()).isEqualTo(1);
        }
    }
}
