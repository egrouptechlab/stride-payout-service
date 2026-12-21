package com.stride.payout.provider.http;

import java.time.Duration;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** A freshly issued provider token and how long the provider says it stays valid. */
@Getter
@RequiredArgsConstructor
public class AccessToken {
    private final String value;
    private final Duration lifetime;

    @Override
    public String toString() { return "AccessToken[redacted]"; }
}
