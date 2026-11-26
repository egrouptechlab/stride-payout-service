package com.stride.payout.dto;

import com.stride.payout.provider.spi.PayoutAttemptState;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** One provider submission in a payout's delivery timeline. */
@Getter
@RequiredArgsConstructor
public class PayoutAttemptResponse {
    private final Integer attemptNumber;
    private final String providerCode;
    private final PayoutAttemptState state;
    private final String responseCode;
    private final String responseDescription;
    private final LocalDateTime startedAt;
    private final LocalDateTime respondedAt;
    private final int tryCount;
}
