package com.stride.payout.repository;

import com.stride.payout.enums.MerchantWebhookStatus;
import com.stride.payout.model.MerchantWebhook;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Accesses persisted merchant webhook deliveries. Each row identifies its endpoint, payload,
 * idempotency key, and next attempt independently of the payout result event publisher.
 */
public interface MerchantWebhookRepository extends JpaRepository<MerchantWebhook, Long> {

    /** Locks one due row for delivery; an endpoint that's been deactivated since stays outside this set. */
    @Query(value = """
            SELECT TOP (1) w.* FROM dbo.merchant_webhook AS w WITH (UPDLOCK, READPAST, ROWLOCK)
            JOIN dbo.merchant_webhook_endpoint AS e ON e.id = w.endpoint_id
            WHERE w.status IN ('PENDING', 'FAILED') AND e.status = 'ACTIVE' AND w.next_attempt_at <= :now
            ORDER BY w.next_attempt_at, w.id
            """, nativeQuery = true)
    List<MerchantWebhook> findNextDue(@Param("now") LocalDateTime now);

    /** Rows a delivery result may still update; anything else was already resolved by a newer claim. */
    List<MerchantWebhookStatus> UNRESOLVED_STATUSES = List.of(MerchantWebhookStatus.PENDING, MerchantWebhookStatus.FAILED);

    /** A delivered row is terminal; never touches one already resolved by a newer claim. */
    default int markDelivered(Long id, LocalDateTime now) {
        return markDelivered(id, MerchantWebhookStatus.DELIVERED, UNRESOLVED_STATUSES,
                MerchantWebhookStatus.DELIVERED.getDescription(), now);
    }

    @Modifying
    @Query("UPDATE MerchantWebhook w SET w.status = :status, "
            + "w.nextAttemptAt = NULL, w.statusDescription = :description, w.updatedAt = :now "
            + "WHERE w.id = :id AND w.status IN (:fromStatuses)")
    int markDelivered(@Param("id") Long id, @Param("status") MerchantWebhookStatus status,
            @Param("fromStatuses") Collection<MerchantWebhookStatus> fromStatuses,
            @Param("description") String description, @Param("now") LocalDateTime now);

    default int markFailedForRetry(Long id, String description, LocalDateTime nextAttemptAt, LocalDateTime now) {
        return markFailedForRetry(id, MerchantWebhookStatus.FAILED, UNRESOLVED_STATUSES,
                description, nextAttemptAt, now);
    }

    @Modifying
    @Query("UPDATE MerchantWebhook w SET w.status = :status, "
            + "w.nextAttemptAt = :nextAttemptAt, w.statusDescription = :description, w.updatedAt = :now "
            + "WHERE w.id = :id AND w.status IN (:fromStatuses)")
    int markFailedForRetry(@Param("id") Long id, @Param("status") MerchantWebhookStatus status,
            @Param("fromStatuses") Collection<MerchantWebhookStatus> fromStatuses,
            @Param("description") String description, @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("now") LocalDateTime now);

    default int markDead(Long id, String description, LocalDateTime now) {
        return markDead(id, MerchantWebhookStatus.DEAD, UNRESOLVED_STATUSES,
                description, now);
    }

    @Modifying
    @Query("UPDATE MerchantWebhook w SET w.status = :status, "
            + "w.nextAttemptAt = NULL, w.statusDescription = :description, w.updatedAt = :now "
            + "WHERE w.id = :id AND w.status IN (:fromStatuses)")
    int markDead(@Param("id") Long id, @Param("status") MerchantWebhookStatus status,
            @Param("fromStatuses") Collection<MerchantWebhookStatus> fromStatuses,
            @Param("description") String description, @Param("now") LocalDateTime now);
}
