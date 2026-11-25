package com.stride.payout.repository;

import com.stride.payout.model.FeePlan;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Resolves fee plan definitions by stable code for configuration. Calculated rates come from the
 * tiers attached to the selected plan, not from this row alone.
 */
@Repository
public interface FeePlanRepository extends JpaRepository<FeePlan, Long> {

    Optional<FeePlan> findByCode(String code);
}
