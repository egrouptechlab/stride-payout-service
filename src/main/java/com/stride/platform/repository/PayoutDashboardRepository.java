package com.stride.platform.repository;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.Payout;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.platform.dto.PayoutCompletedBucketRow;
import com.stride.platform.dto.PayoutCompletionTimeRow;
import com.stride.platform.dto.PayoutFailureCodeRow;
import com.stride.platform.dto.PayoutMerchantPaidRow;
import com.stride.platform.dto.PayoutProviderOutcomeRow;
import com.stride.platform.dto.PayoutStatusCountRow;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Read-only aggregates over {@code payout_request} for the ops payouts dashboard, across every
 * merchant. Each query is bounded by a half-open {@code [from, to)} range on one timestamp
 * ({@code completedAt}, {@code submittedAt} or {@code createdAt}), resolved by the service from
 * EAT days, and narrowed by the same optional filters, so none reads outside the period.
 */
public interface PayoutDashboardRepository extends Repository<Payout, Long> {

    String SCOPE = """
            AND (:merchantId IS NULL OR p.merchantId = :merchantId)
            AND (:destinationType IS NULL OR p.destinationType = :destinationType)
            AND (:payoutType IS NULL OR p.payoutType = :payoutType)
            """;

    String COMPLETED_IN = "AND p.completedAt >= :from AND p.completedAt < :to\n";

    /**
     * Payouts in {@code statuses} that completed in the range, per stored hour, status and currency.
     * The hour and date are of the stored (UTC) value; the service shifts them into EAT.
     */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutCompletedBucketRow(
                extract(date from p.completedAt), extract(hour from p.completedAt), p.status, p.currency,
                COUNT(p), SUM(p.amount), SUM(p.merchantCharges))
            FROM Payout p
            WHERE p.status IN :statuses
            """ + COMPLETED_IN + SCOPE + """
            GROUP BY extract(date from p.completedAt), extract(hour from p.completedAt), p.status, p.currency
            """)
    List<PayoutCompletedBucketRow> completedBuckets(
            @Param("statuses") Collection<PayoutStatus> statuses,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType);

    /** Payouts submitted in the range, per current status: the same rows the report's status counts read. */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutStatusCountRow(p.status, COUNT(p))
            FROM Payout p
            WHERE p.submittedAt >= :from AND p.submittedAt < :to
            """ + SCOPE + "GROUP BY p.status")
    List<PayoutStatusCountRow> submittedByStatus(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType);

    /**
     * Payouts in {@code statuses} that completed in the range, per provider of the attempt that
     * ended them (the one in a terminal {@code states} state) and status.
     */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutProviderOutcomeRow(
                pp.id, pp.code, pp.name, p.status, COUNT(DISTINCT p.id))
            FROM Payout p
            JOIN PayoutAttempt a ON a.payoutId = p.id
            JOIN PaymentProvider pp ON pp.code = a.providerCode
            WHERE p.status IN :statuses AND a.state IN :states
            """ + COMPLETED_IN + SCOPE + """
            GROUP BY pp.id, pp.code, pp.name, p.status
            """)
    List<PayoutProviderOutcomeRow> endedByProvider(
            @Param("statuses") Collection<PayoutStatus> statuses,
            @Param("states") Collection<PayoutAttemptState> states,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType);

    /**
     * Payouts still UNKNOWN that were requested in the range, per provider of their UNKNOWN
     * attempt. An UNKNOWN payout has no {@code completedAt}, so these are dated by {@code createdAt}.
     */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutProviderOutcomeRow(
                pp.id, pp.code, pp.name, p.status, COUNT(DISTINCT p.id))
            FROM Payout p
            JOIN PayoutAttempt a ON a.payoutId = p.id
            JOIN PaymentProvider pp ON pp.code = a.providerCode
            WHERE p.status = :status AND a.state = :state
            AND p.createdAt >= :from AND p.createdAt < :to
            """ + SCOPE + """
            GROUP BY pp.id, pp.code, pp.name, p.status
            """)
    List<PayoutProviderOutcomeRow> unknownByProvider(
            @Param("status") PayoutStatus status,
            @Param("state") PayoutAttemptState state,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType);

    /** Payouts in {@code status} that completed in the range, per result code, largest first. */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutFailureCodeRow(p.resultCode, COUNT(p))
            FROM Payout p
            WHERE p.status = :status
            """ + COMPLETED_IN + SCOPE + """
            GROUP BY p.resultCode
            ORDER BY COUNT(p) DESC, p.resultCode
            """)
    List<PayoutFailureCodeRow> failureCodes(
            @Param("status") PayoutStatus status,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType,
            Pageable limit);

    /**
     * What each merchant was paid out per currency, by payouts in {@code status} that completed in
     * the range; per currency, largest first. One row per merchant and currency.
     */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutMerchantPaidRow(
                p.merchantId, m.tradingName, p.currency, COUNT(p), SUM(p.amount))
            FROM Payout p
            JOIN Merchant m ON m.id = p.merchantId
            WHERE p.status = :status
            """ + COMPLETED_IN + SCOPE + """
            GROUP BY p.merchantId, m.tradingName, p.currency
            ORDER BY p.currency, SUM(p.amount) DESC, p.merchantId
            """)
    List<PayoutMerchantPaidRow> paidByMerchant(
            @Param("status") PayoutStatus status,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType);

    /** Request and completion times of the payouts in {@code status} that completed in the range. */
    @Query("""
            SELECT new com.stride.platform.dto.PayoutCompletionTimeRow(p.createdAt, p.completedAt)
            FROM Payout p
            WHERE p.status = :status
            """ + COMPLETED_IN + SCOPE)
    List<PayoutCompletionTimeRow> completionTimes(
            @Param("status") PayoutStatus status,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("merchantId") Long merchantId,
            @Param("destinationType") String destinationType,
            @Param("payoutType") PayoutType payoutType);
}
