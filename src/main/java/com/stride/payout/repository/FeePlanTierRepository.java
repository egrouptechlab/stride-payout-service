package com.stride.payout.repository;

import com.stride.payout.model.FeePlanTier;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Loads all amount bands for one or more fee plans. Charge calculation requires an unambiguous
 * matching tier for each selected plan before a payout is created.
 */
@Repository
public interface FeePlanTierRepository extends JpaRepository<FeePlanTier, Long> {

    List<FeePlanTier> findByFeePlanId(Long feePlanId);

    List<FeePlanTier> findByFeePlanIdIn(List<Long> feePlanIds);
}
