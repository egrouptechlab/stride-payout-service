package com.stride.payout.repository;

import com.stride.payout.model.Merchant;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Resolves the local merchant row from Identity's organisation ID. Merchant API calls use this
 * lookup to derive ownership from authenticated claims rather than a request body merchant ID.
 */
@Repository
public interface MerchantRepository extends JpaRepository<Merchant, Long> {

    Optional<Merchant> findByOrganisationId(Long organisationId);

    /** The merchant flagged {@code is_system}; a unique index allows at most one. */
    Optional<Merchant> findBySystemTrue();
}
