package com.stride.payout.provider.http;

import java.time.Instant;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Provider token and the instant when it must be refreshed. */
@Getter
@RequiredArgsConstructor
final class CachedToken {
    private final String value;
    private final Instant refreshAt;
}
