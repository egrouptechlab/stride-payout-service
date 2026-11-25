package com.stride.payout.repository;

import com.stride.payout.model.Payout;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * Loads payouts by merchant origin reference for idempotency and by public ID for owned status
 * reads. Callback persistence locks a payout row before applying a provider result.
 */
public interface PayoutRepository extends JpaRepository<Payout, Long> {
    Optional<Payout> findByMerchantIdAndMerchantTransactionReference(Long merchantId, String reference);
    Optional<Payout> findByPublicIdAndMerchantId(UUID publicId, Long merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payout p WHERE p.id = :id")
    Optional<Payout> findByIdForUpdate(Long id);
}
