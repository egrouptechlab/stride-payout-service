package com.stride.platform.repository;

import com.stride.payout.model.Payout;
import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.dto.PayoutTotalDto;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Read-only ops report over {@code payout_request}, across every merchant. Declares no
 * save/delete: report code has no business writing to a row the dispatch worker pessimistic-locks
 * ({@code PayoutRepository#findByIdForUpdate}). The page, its count, and every filter field share
 * one {@code WHERE} clause so a filtered count can never drift from the rows it describes. The
 * date bounds are resolved by the service from the filter's date-only range and compared against
 * {@code submittedAt}/{@code completedAt}.
 */
public interface PayoutReportRepository extends Repository<Payout, Long> {

    /** The select list for {@link PayoutReportRowDto}, in its constructor's order; shared by the list and detail reads. */
    String SELECT_ROW = """
            SELECT new com.stride.platform.dto.PayoutReportRowDto(
                p.publicId, p.merchantId, m.tradingName, m.merchantCode, ms.serviceCode,
                p.merchantTransactionReference, p.destinationType, p.destinationAccount, p.recipientName,
                pa.identifier, pa.name, pp.code, pp.name, p.amount, p.currency,
                p.customerCharges, p.merchantCharges, p.providerRequestId, p.providerTransactionId,
                p.createdAt, p.submittedAt, p.completedAt, p.updatedAt,
                p.status, p.statusDescription, p.resultCode, p.resultDescription, p.payoutType)
            """;

    String JOINS = """
            FROM Payout p
            JOIN Merchant m ON m.id = p.merchantId
            JOIN MerchantService ms ON ms.id = p.merchantServiceId
            JOIN PayoutAccount pa ON pa.id = p.payoutAccountId
            JOIN PaymentProvider pp ON pp.id = pa.paymentProviderId
            """;

    String FROM_WHERE = JOINS + """
            WHERE (:#{#filters.status} IS NULL OR p.status = :#{#filters.status})
            AND (:#{#filters.destinationType} IS NULL OR p.destinationType = :#{#filters.destinationType})
            AND (:#{#filters.payoutType} IS NULL OR p.payoutType = :#{#filters.payoutType})
            AND (:#{#filters.merchantId} IS NULL OR p.merchantId = :#{#filters.merchantId})
            AND (:#{#filters.merchantServiceId} IS NULL OR p.merchantServiceId = :#{#filters.merchantServiceId})
            AND (:#{#filters.payoutAccountIdentifier} IS NULL OR pa.identifier = :#{#filters.payoutAccountIdentifier})
            AND (:#{#filters.providerCode} IS NULL OR pp.code = :#{#filters.providerCode})
            AND (:#{#filters.merchantTransactionReference} IS NULL
                 OR p.merchantTransactionReference = :#{#filters.merchantTransactionReference})
            AND (:submittedFrom IS NULL OR p.submittedAt >= :submittedFrom)
            AND (:submittedTo IS NULL OR p.submittedAt < :submittedTo)
            AND (:completedFrom IS NULL OR p.completedAt >= :completedFrom)
            AND (:completedTo IS NULL OR p.completedAt < :completedTo)
            AND (:#{#filters.minAmount} IS NULL OR p.amount >= :#{#filters.minAmount})
            AND (:#{#filters.maxAmount} IS NULL OR p.amount <= :#{#filters.maxAmount})
            """;

    @Query(value = SELECT_ROW + FROM_WHERE + """
            ORDER BY CASE WHEN p.submittedAt IS NULL THEN 1 ELSE 0 END, p.submittedAt DESC, p.id DESC
            """,
            countQuery = "SELECT COUNT(p) " + FROM_WHERE)
    Page<PayoutReportRowDto> findAllWithFilters(
            @Param("filters") PayoutReportFilterDto filters,
            @Param("submittedFrom") LocalDateTime submittedFrom,
            @Param("submittedTo") LocalDateTime submittedTo,
            @Param("completedFrom") LocalDateTime completedFrom,
            @Param("completedTo") LocalDateTime completedTo,
            Pageable pageable);

    /**
     * The amount and both charges summed per currency over every row {@link #findAllWithFilters}
     * would match, across all its pages; same {@code WHERE} clause, so the totals always describe
     * exactly the rows listed. A currency with no matching rows is absent rather than zero.
     */
    @Query("SELECT new com.stride.platform.dto.PayoutTotalDto("
            + "p.currency, SUM(p.amount), SUM(p.customerCharges), SUM(p.merchantCharges)) "
            + FROM_WHERE + "GROUP BY p.currency ORDER BY p.currency")
    List<PayoutTotalDto> sumByCurrency(
            @Param("filters") PayoutReportFilterDto filters,
            @Param("submittedFrom") LocalDateTime submittedFrom,
            @Param("submittedTo") LocalDateTime submittedTo,
            @Param("completedFrom") LocalDateTime completedFrom,
            @Param("completedTo") LocalDateTime completedTo);

    /** The single-payout read behind the ops detail route, with the same joined names as the list. */
    @Query(SELECT_ROW + JOINS + "WHERE p.publicId = :publicId")
    Optional<PayoutReportRowDto> findRowByPublicId(@Param("publicId") UUID publicId);

    /**
     * Resolves a payout's internal ID from its public one, for the attempts/callbacks ops reads -
     * both are keyed by {@code payout_id}, not the public UUID.
     */
    Optional<Payout> findByPublicId(UUID publicId);
}
