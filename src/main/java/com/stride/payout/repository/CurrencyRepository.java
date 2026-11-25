package com.stride.payout.repository;

import com.stride.payout.model.Currency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Checks locally seeded currency codes used by identity synchronization. A deleted code cannot
 * be assigned to a newly synchronized merchant; payout eligibility separately checks its source
 * account's currency row.
 */
@Repository
public interface CurrencyRepository extends JpaRepository<Currency, Short> {

    boolean existsByCurrencyCodeAndDeletedFalse(String currencyCode);
}
