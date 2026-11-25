package com.stride.payout.repository;

import com.stride.payout.model.PayoutCharge;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores charge lines alongside the payout created with them. These rows preserve the applied
 * fee plan and payer split after merchant charge configuration changes.
 */
public interface PayoutChargeRepository extends JpaRepository<PayoutCharge, Long> {
    List<PayoutCharge> findByPayoutIdOrderByIdAsc(Long payoutId);
}
