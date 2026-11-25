package com.stride.payout.repository;

import org.springframework.data.domain.Pageable;
import java.util.List;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.provider.spi.PayoutAttemptState;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * Reads provider attempts and atomically claims the first submission. The guarded update changes
 * state only from PREPARED to CALLING, so competing message deliveries cannot both call a provider.
 */
public interface PayoutAttemptRepository extends JpaRepository<PayoutAttempt, Long> {
    Optional<PayoutAttempt> findByPayoutIdAndAttemptNumber(Long payoutId, Integer attemptNumber);
    Optional<PayoutAttempt> findBySourceAccountIdAndProviderCorrelationId(Long accountId, String correlationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PayoutAttempt a WHERE a.id = :id")
    Optional<PayoutAttempt> findByIdForUpdate(Long id);

    /**
     * Atomically changes PREPARED to CALLING. A result of one grants exactly one delivery the
     * right to call the provider; zero means another delivery already claimed or closed it.
     * Rows owned by the dispatch worker are never claimed here.
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PayoutAttempt a SET a.state = :calling, a.startedAt = :now "
            + "WHERE a.id = :id AND a.state = :prepared AND a.nextAttemptAt IS NULL")
    int claim(Long id, PayoutAttemptState prepared, PayoutAttemptState calling, LocalDateTime now);

    /** The worker's claim: the row must be one it owns and be due. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PayoutAttempt a SET a.state = :calling, a.startedAt = :now "
            + "WHERE a.id = :id AND a.state = :prepared AND a.nextAttemptAt <= :now")
    int claimDue(Long id, PayoutAttemptState prepared, PayoutAttemptState calling, LocalDateTime now);

    @Query("SELECT a.id FROM PayoutAttempt a WHERE a.state = :prepared AND a.nextAttemptAt <= :now "
            + "ORDER BY a.nextAttemptAt")
    List<Long> findDueIds(PayoutAttemptState prepared, LocalDateTime now, Pageable page);

    /** Worker claims that have not reported since the cutoff. */
    @Query("SELECT a.id FROM PayoutAttempt a WHERE a.state = :calling AND a.nextAttemptAt IS NOT NULL "
            + "AND a.startedAt < :cutoff")
    List<Long> findStaleIds(PayoutAttemptState calling, LocalDateTime cutoff);

    /** Only a Finance timeout leaves an unsent row with a failure time but no next try. */
    @Query("SELECT a FROM PayoutAttempt a WHERE a.state = :prepared AND a.nextAttemptAt IS NULL "
            + "AND a.firstFailedAt IS NOT NULL")
    List<PayoutAttempt> findHeldOnFinanceTimeout(PayoutAttemptState prepared);

    /** API payouts left unsent from before the worker existed; they are never sent automatically. */
    @Query("SELECT a FROM PayoutAttempt a, Payout p WHERE p.id = a.payoutId AND p.channel = 'API' "
            + "AND a.state = :prepared AND a.nextAttemptAt IS NULL AND a.firstFailedAt IS NULL")
    List<PayoutAttempt> findLegacyUnsent(PayoutAttemptState prepared);
}
