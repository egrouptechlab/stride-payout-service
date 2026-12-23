package com.stride.payout.repository;

import org.springframework.data.domain.Pageable;
import java.util.List;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Reads provider attempts and atomically claims the first submission. The guarded update changes
 * state only from PREPARED to CALLING, so competing message deliveries cannot both call a provider.
 */
public interface PayoutAttemptRepository extends JpaRepository<PayoutAttempt, Long> {
    Optional<PayoutAttempt> findByPayoutIdAndAttemptNumber(Long payoutId, Integer attemptNumber);
    /**
     * A payout's provider submissions, oldest first, with the provider's name joined in by its code.
     * A LEFT JOIN so an attempt is never dropped from the timeline, even for an unknown code.
     */
    @Query("""
            SELECT new com.stride.payout.dto.PayoutAttemptResponse(
                a.attemptNumber, a.providerCode, pp.name, a.state, a.responseCode, a.responseDescription,
                a.startedAt, a.respondedAt, a.tryCount)
            FROM PayoutAttempt a
            LEFT JOIN PaymentProvider pp ON pp.code = a.providerCode
            WHERE a.payoutId = :payoutId
            ORDER BY a.attemptNumber
            """)
    List<PayoutAttemptResponse> findAttemptResponsesByPayoutId(@Param("payoutId") Long payoutId);
    Optional<PayoutAttempt> findBySourceAccountIdAndProviderCorrelationId(Long accountId, String correlationId);

    /**
     * Resolves the source account for a callback whose URL carries no account of its own (Daraja's
     * B2C ResultURL body has no shortcode field). Assumes the provider's correlation ID is globally
     * unique, which Safaricom's ConversationID already is.
     */
    Optional<PayoutAttempt> findByProviderCorrelationId(String correlationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PayoutAttempt a WHERE a.id = :id")
    Optional<PayoutAttempt> findByIdForUpdate(Long id);

    /**
     * Atomically changes PREPARED to CALLING. A result of one grants exactly one delivery the
     * right to call the provider; zero means another delivery already claimed or closed it.
     * Rows owned by the dispatch worker are never claimed here.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PayoutAttempt a SET a.state = :calling, a.startedAt = :now, a.updatedAt = :now "
            + "WHERE a.id = :id AND a.state = :prepared AND a.nextAttemptAt IS NULL")
    int claim(Long id, PayoutAttemptState prepared, PayoutAttemptState calling, LocalDateTime now);

    /** The worker's claim: the row must be one it owns and be due. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PayoutAttempt a SET a.state = :calling, a.startedAt = :now, a.updatedAt = :now "
            + "WHERE a.id = :id AND a.state = :prepared AND a.nextAttemptAt <= :now")
    int claimDue(Long id, PayoutAttemptState prepared, PayoutAttemptState calling, LocalDateTime now);

    @Query("SELECT a.id FROM PayoutAttempt a WHERE a.state = :prepared AND a.nextAttemptAt <= :now "
            + "ORDER BY a.nextAttemptAt")
    List<Long> findDueIds(PayoutAttemptState prepared, LocalDateTime now, Pageable page);

    /** Worker claims that have not reported since the cutoff. */
    @Query("SELECT a.id FROM PayoutAttempt a WHERE a.state = :calling AND a.nextAttemptAt IS NOT NULL "
            + "AND a.startedAt < :cutoff")
    List<Long> findStaleIds(PayoutAttemptState calling, LocalDateTime cutoff);

    /** API payouts left unsent from before the worker existed; they are never sent automatically. */
    @Query("SELECT a FROM PayoutAttempt a, Payout p WHERE p.id = a.payoutId AND p.channel = 'API' "
            + "AND a.state = :prepared AND a.nextAttemptAt IS NULL AND a.firstFailedAt IS NULL")
    List<PayoutAttempt> findLegacyUnsent(PayoutAttemptState prepared);
}
