package com.stride.platform.dto;

import java.time.LocalDateTime;
import lombok.Value;

/** When one paid payout was requested and when it completed, for the completion-time percentiles. */
@Value
public class PayoutCompletionTimeRow {
    LocalDateTime createdAt;
    LocalDateTime completedAt;
}
