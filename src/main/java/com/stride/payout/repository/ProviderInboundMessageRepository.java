package com.stride.payout.repository;

import com.stride.payout.model.ProviderInboundMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * An inbound row is written once and, best-effort, linked to the payout it turned out to belong
 * to; {@link #updatePayoutId} is a direct update rather than load-mutate-save since that is all
 * the backfill needs.
 */
public interface ProviderInboundMessageRepository extends JpaRepository<ProviderInboundMessage, Long> {
    @Modifying
    @Query("update ProviderInboundMessage m set m.payoutId = :payoutId where m.id = :id")
    void updatePayoutId(@Param("id") Long id, @Param("payoutId") Long payoutId);
}
