package com.stride.payout.repository;

import com.stride.payout.model.MerchantServiceCharge;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Stores effective-dated service charge assignments. Current rows include their start time
 * and exclude their end time; a null end remains open.
 */
@Repository
public interface MerchantServiceChargeRepository extends JpaRepository<MerchantServiceCharge, Long> {

    Optional<MerchantServiceCharge> findByMerchantServiceIdAndChargeTypeIdAndEffectiveFrom(
            Long merchantServiceId, Long chargeTypeId, LocalDateTime effectiveFrom);

    @Query("SELECT m FROM MerchantServiceCharge m WHERE m.merchantServiceId = :merchantServiceId "
            + "AND m.effectiveFrom <= :now AND (m.effectiveTo IS NULL OR m.effectiveTo > :now)")
    List<MerchantServiceCharge> findCurrentlyEffective(@Param("merchantServiceId") Long merchantServiceId,
                                                         @Param("now") LocalDateTime now);
}
