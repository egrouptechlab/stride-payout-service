package com.stride.payout.repository;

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
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE PayoutAttempt a SET a.state = :calling, a.startedAt = :now "
            + "WHERE a.id = :id AND a.state = :prepared")
    int claim(Long id, PayoutAttemptState prepared, PayoutAttemptState calling, LocalDateTime now);
}
