package com.stride.payout.service.webhook;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One merchant webhook the sender has claimed to deliver now. Claiming moved the row's
 * {@code next_attempt_at} past this attempt's timeout and committed, so no other instance picks it
 * up meanwhile and the HTTP call runs with no database lock held. If the app dies mid-delivery,
 * the row becomes due again on its own. Holds everything the HTTP call needs, so delivery does not
 * read the database.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class ClaimedWebhook {
    private Long webhookId;
    private String idempotencyKey;
    private String eventType;
    private String payload;
    private String endpointUrl;
    private short nextAttemptNo;
    /** Log correlation only, via {@link com.stride.shared.util.LogContext}; {@code null} for a batch webhook. */
    private Long payoutId;
}
