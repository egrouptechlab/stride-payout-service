package com.stride.payout.repository;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.model.ChargeType;
import java.util.List;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Loads charge definitions by stable code for configuration and by status for payout pricing.
 * Only ACTIVE types are considered when a payout's charge snapshot is resolved.
 */
@Repository
public interface ChargeTypeRepository extends JpaRepository<ChargeType, Long> {

    Optional<ChargeType> findByCode(String code);

    List<ChargeType> findByStatus(ActiveStatus status);
}
