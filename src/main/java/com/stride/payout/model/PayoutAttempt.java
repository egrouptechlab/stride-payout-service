package com.stride.payout.model;

import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.shared.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One committed provider submission for a payout. Claiming changes PREPARED to CALLING before the
 * network call; an accepted or uncertain attempt is never submitted again on Rabbit redelivery.
 * The provider correlation ID links later callbacks to this attempt.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "payout_attempt")
public class PayoutAttempt extends BaseEntity {
    @Column(name = "payout_id", nullable = false)
    private Long payoutId;
    @Column(name = "attempt_number", nullable = false)
    private Integer attemptNumber;
    @Column(name = "provider_code", nullable = false)
    private String providerCode;
    @Column(name = "source_account_id", nullable = false)
    private Long sourceAccountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PayoutAttemptState state;
    @Column(name = "provider_correlation_id")
    private String providerCorrelationId;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(name = "response_code")
    private String responseCode;
    @Column(name = "response_description")
    private String responseDescription;
    @Column(name = "started_at")
    private LocalDateTime startedAt;
    @Column(name = "responded_at")
    private LocalDateTime respondedAt;
    /** Set only for payouts the dispatch worker owns; the time it may next try to send. */
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;
    /** Start of the current run of failures to send, used to give up after the retry window. */
    @Column(name = "first_failed_at")
    private LocalDateTime firstFailedAt;
    @Column(name = "try_count", nullable = false)
    private int tryCount;
}
