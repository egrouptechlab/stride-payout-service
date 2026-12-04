package com.stride.payout.messaging.publish;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PayoutOutboxRepository extends JpaRepository<PayoutOutboxEvent, Long> {
    /** Undelivered rows that still have attempts left and are due, oldest first. */
    @Query("SELECT e FROM PayoutOutboxEvent e WHERE e.publishedAt IS NULL AND e.attemptCount < :maxAttempts "
            + "AND (e.nextAttemptAt IS NULL OR e.nextAttemptAt <= :now) ORDER BY e.id")
    List<PayoutOutboxEvent> findDue(int maxAttempts, LocalDateTime now, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM PayoutOutboxEvent e WHERE e.id = :id")
    Optional<PayoutOutboxEvent> findByIdForUpdate(Long id);
}
