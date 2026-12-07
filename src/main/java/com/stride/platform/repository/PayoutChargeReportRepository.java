package com.stride.platform.repository;

import com.stride.payout.model.PayoutCharge;
import com.stride.platform.dto.ChargeTotalDto;
import com.stride.platform.dto.PayoutChargeReportFilterDto;
import com.stride.platform.dto.PayoutChargeReportRowDto;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Read-only ops report over {@code payout_charge}, across every merchant. Declares no
 * save/delete. The page, its count, and the per-currency totals share one {@code WHERE} clause,
 * so the totals always add up to the rows the list returns. {@code ChargeType}/{@code FeePlan}
 * are LEFT JOINs, not inner, so a charge line is never dropped - or its amount left out of the
 * totals - even if its type or plan were unreachable, matching
 * {@code PayoutChargeRepository#findChargeResponsesByPayoutId}'s existing choice for the same
 * join. {@code Merchant}/{@code MerchantService} stay inner joins: {@code Payout.merchantId} and
 * {@code merchantServiceId} are NOT NULL. There is no {@code Currency} entity to join for the
 * row/total currency - {@code payout_request.currency} is a plain column, read directly off
 * {@code Payout}. The date bounds are resolved by the service from the filter's date-only range
 * and compared against the charge's own {@code createdAt}.
 */
public interface PayoutChargeReportRepository extends Repository<PayoutCharge, Long> {

    String FROM_WHERE = """
            FROM PayoutCharge c
            JOIN Payout p ON p.id = c.payoutId
            JOIN Merchant m ON m.id = p.merchantId
            JOIN MerchantService ms ON ms.id = p.merchantServiceId
            LEFT JOIN ChargeType ct ON ct.id = c.chargeTypeId
            LEFT JOIN FeePlan fp ON fp.id = c.feePlanId
            WHERE (:#{#filters.merchantId} IS NULL OR p.merchantId = :#{#filters.merchantId})
            AND (:#{#filters.merchantServiceId} IS NULL OR p.merchantServiceId = :#{#filters.merchantServiceId})
            AND (:#{#filters.chargeTypeId} IS NULL OR c.chargeTypeId = :#{#filters.chargeTypeId})
            AND (:#{#filters.paidBy} IS NULL OR c.paidBy = :#{#filters.paidBy})
            AND (:#{#filters.payoutStatus} IS NULL OR p.status = :#{#filters.payoutStatus})
            AND (:#{#filters.payoutPublicId} IS NULL OR p.publicId = :#{#filters.payoutPublicId})
            AND (:createdFrom IS NULL OR c.createdAt >= :createdFrom)
            AND (:createdTo IS NULL OR c.createdAt < :createdTo)
            """;

    @Query(value = """
            SELECT new com.stride.platform.dto.PayoutChargeReportRowDto(
                p.publicId, p.merchantTransactionReference, p.status, m.tradingName, m.merchantCode,
                ms.serviceCode, ct.code, ct.name, fp.code, fp.name, c.paidBy, c.baseAmount,
                c.amount, c.payeeRef, c.ledgerAccountCode, p.currency, c.createdAt)
            """ + FROM_WHERE + """
            ORDER BY c.createdAt DESC, c.id DESC
            """,
            countQuery = "SELECT COUNT(c) " + FROM_WHERE)
    Page<PayoutChargeReportRowDto> findAllWithFilters(
            @Param("filters") PayoutChargeReportFilterDto filters,
            @Param("createdFrom") LocalDateTime createdFrom,
            @Param("createdTo") LocalDateTime createdTo,
            Pageable pageable);

    @Query("SELECT new com.stride.platform.dto.ChargeTotalDto(p.currency, SUM(c.amount)) "
            + FROM_WHERE + " GROUP BY p.currency ORDER BY p.currency")
    List<ChargeTotalDto> sumAmountByCurrency(
            @Param("filters") PayoutChargeReportFilterDto filters,
            @Param("createdFrom") LocalDateTime createdFrom,
            @Param("createdTo") LocalDateTime createdTo);
}
