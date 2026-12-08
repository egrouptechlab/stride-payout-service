package com.stride.platform.dto;

import java.time.LocalDateTime;

/** When one paid payout was requested and when it completed, for the completion-time percentiles. */
public record PayoutCompletionTimeRow(LocalDateTime createdAt, LocalDateTime completedAt) {
}
