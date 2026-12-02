package com.stride.payout.repository;

import com.stride.payout.model.ProviderPayoutCallback;
import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/**
 * Deduplicates provider callbacks by account, type, and payload hash. Unmatched rows are loaded
 * under a write lock after the first attempt receives its provider correlation ID.
 */
public interface ProviderPayoutCallbackRepository extends JpaRepository<ProviderPayoutCallback, Long> {
    boolean existsByPayoutAccountIdAndMessageTypeAndPayloadSha256(Long accountId, String type, byte[] hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<ProviderPayoutCallback> findByPayoutAccountIdAndProviderRequestIdAndDecisionOrderByIdAsc(
            Long accountId, String correlationId, String decision);

    List<ProviderPayoutCallback> findByPayoutIdOrderByIdAsc(Long payoutId);
}
