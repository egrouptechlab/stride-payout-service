package com.stride.payout.dto;

import com.stride.payout.provider.spi.PayoutAttemptState;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One provider submission in a payout's delivery timeline, with the provider's name joined in by
 * {@code PayoutAttemptRepository#findAttemptResponsesByPayoutId}. The constructor is that query's
 * JPQL constructor target, so field order must match its select list.
 */
@Getter
@RequiredArgsConstructor
public class PayoutAttemptResponse {
    private final Integer attemptNumber;
    private final String providerCode;
    private final String providerName;
    private final PayoutAttemptState state;
    private final String responseCode;
    private final String responseDescription;
    private final LocalDateTime startedAt;
    private final LocalDateTime respondedAt;
    private final int tryCount;
}
