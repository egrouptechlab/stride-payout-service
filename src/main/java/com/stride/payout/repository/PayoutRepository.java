package com.stride.payout.repository;

import com.stride.payout.dto.PayoutFilterDto;
import com.stride.payout.dto.PayoutLookupNames;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Loads payouts by merchant origin reference for idempotency and by public ID for owned status
 * reads. Callback persistence locks a payout row before applying a provider result.
 */
public interface PayoutRepository extends JpaRepository<Payout, Long> {
    Optional<Payout> findByMerchantIdAndMerchantTransactionReference(Long merchantId, String reference);
    Optional<Payout> findByPublicIdAndMerchantId(UUID publicId, Long merchantId);
    Optional<Payout> findByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payout p WHERE p.id = :id")
    Optional<Payout> findByIdForUpdate(Long id);

    /**
     * Merchant-scoped, filtered listing. {@code merchantId} and the date bounds are bound
     * separately from {@code filters} - the caller resolves and owns each outside the DTO a
     * request can populate (the date bounds also need converting from the DTO's date-only range
     * to a start/end-of-day {@code LocalDateTime} before they can compare against
     * {@code submittedAt}/{@code completedAt}), so neither can be supplied by caller input.
     */
    @Query("""
            SELECT p FROM Payout p
            WHERE p.merchantId = :merchantId
            AND (:#{#filters.status} IS NULL OR p.status = :#{#filters.status})
            AND (:#{#filters.destinationType} IS NULL OR p.destinationType = :#{#filters.destinationType})
            AND (:#{#filters.payoutAccountIdentifier} IS NULL OR p.payoutAccountId IN
                 (SELECT a.id FROM PayoutAccount a WHERE a.identifier = :#{#filters.payoutAccountIdentifier}))
            AND (:#{#filters.serviceCode} IS NULL OR p.merchantServiceId IN
                 (SELECT ms.id FROM MerchantService ms WHERE ms.serviceCode = :#{#filters.serviceCode}))
            AND (:#{#filters.merchantTransactionId} IS NULL
                 OR p.merchantTransactionReference = :#{#filters.merchantTransactionId})
            AND (:#{#filters.destinationAccount} IS NULL OR p.destinationAccount = :#{#filters.destinationAccount})
            AND (:submittedFrom IS NULL OR p.submittedAt >= :submittedFrom)
            AND (:submittedTo IS NULL OR p.submittedAt < :submittedTo)
            AND (:completedFrom IS NULL OR p.completedAt >= :completedFrom)
            AND (:completedTo IS NULL OR p.completedAt < :completedTo)
            AND (:#{#filters.minAmount} IS NULL OR p.amount >= :#{#filters.minAmount})
            AND (:#{#filters.maxAmount} IS NULL OR p.amount <= :#{#filters.maxAmount})
            ORDER BY p.createdAt DESC
            """)
    Page<Payout> findWithFilters(@Param("merchantId") Long merchantId, @Param("filters") PayoutFilterDto filters,
            @Param("submittedFrom") LocalDateTime submittedFrom, @Param("submittedTo") LocalDateTime submittedTo,
            @Param("completedFrom") LocalDateTime completedFrom, @Param("completedTo") LocalDateTime completedTo,
            Pageable pageable);

    /** Ops-facing reconciliation worklist: oldest in-flight payout of the given status first. */
    Page<Payout> findByStatusOrderBySubmittedAtAsc(PayoutStatus status, Pageable pageable);

    /**
     * Display names for report rows already selected by an ownership-scoped or ops query: one
     * joined read per page instead of a lookup per name. Every joined FK on {@code payout} is NOT
     * NULL; the provider is reached through the payout account.
     */
    @Query("""
            SELECT new com.stride.payout.dto.PayoutLookupNames(
                p.id, m.tradingName, m.merchantCode, ms.serviceCode, pa.identifier, pa.name, pp.name)
            FROM Payout p
            JOIN Merchant m ON m.id = p.merchantId
            JOIN MerchantService ms ON ms.id = p.merchantServiceId
            JOIN PayoutAccount pa ON pa.id = p.payoutAccountId
            JOIN PaymentProvider pp ON pp.id = pa.paymentProviderId
            WHERE p.id IN :ids
            """)
    List<PayoutLookupNames> findLookupNamesByIds(@Param("ids") Collection<Long> ids);
}
