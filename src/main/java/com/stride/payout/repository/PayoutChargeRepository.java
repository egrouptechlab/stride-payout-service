package com.stride.payout.repository;

import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.model.PayoutCharge;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores charge lines alongside the payout created with them. These rows preserve the applied
 * fee plan and payer split after merchant charge configuration changes.
 */
public interface PayoutChargeRepository extends JpaRepository<PayoutCharge, Long> {
    List<PayoutCharge> findByPayoutIdOrderByIdAsc(Long payoutId);

    /**
     * A payout's charge lines with their charge type's code and name, in the order applied. A LEFT
     * JOIN so a charge line is never dropped from the response, even if its type were missing.
     */
    @Query("""
            SELECT new com.stride.payout.dto.PayoutChargeResponse(
                ct.code, ct.name, c.baseAmount, c.amount, c.paidBy, c.ledgerAccountCode)
            FROM PayoutCharge c
            LEFT JOIN ChargeType ct ON ct.id = c.chargeTypeId
            WHERE c.payoutId = :payoutId
            ORDER BY c.id
            """)
    List<PayoutChargeResponse> findChargeResponsesByPayoutId(@Param("payoutId") Long payoutId);
}
