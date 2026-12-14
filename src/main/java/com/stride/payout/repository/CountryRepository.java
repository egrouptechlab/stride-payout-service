package com.stride.payout.repository;

import com.stride.payout.model.Country;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Reads locally seeded country data during merchant identity synchronization. The code lookup
 * excludes disabled and deleted rows before a merchant's country ID is updated.
 */
@Repository
public interface CountryRepository extends JpaRepository<Country, Short> {

    Optional<Country> findByCountryCode(String countryCode);

    Optional<Country> findByCountryCodeAndEnabledTrueAndDeletedFalse(String countryCode);
}
