package com.stride.platform.repository;

import com.stride.payout.model.Merchant;
import com.stride.platform.dto.MerchantConfigDto;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Dashboard reads of merchants with the country name joined in, one query per page. Lives in
 * {@code platform} so {@code payout}'s repositories never depend on a dashboard DTO.
 */
public interface MerchantConfigRepository extends Repository<Merchant, Long> {

    String VIEW = """
            SELECT new com.stride.platform.dto.MerchantConfigDto(
                m.id, m.organisationId, m.tradingName, m.email, m.countryId, c.name, m.identityStatus,
                m.merchantCode, m.industryMcc, m.deleted, m.createdAt, m.updatedAt)
            FROM Merchant m LEFT JOIN Country c ON c.id = m.countryId
            """;

    String FILTERS = """
            WHERE m.deleted = false
            AND (:search IS NULL OR LOWER(m.tradingName) LIKE LOWER(CONCAT('%', :search, '%')))
            AND (:merchantCode IS NULL OR m.merchantCode = :merchantCode)
            AND (:organisationId IS NULL OR m.organisationId = :organisationId)
            AND (:identityStatus IS NULL OR m.identityStatus = :identityStatus)
            AND (:countryId IS NULL OR m.countryId = :countryId)
            """;

    /** Non-deleted merchants matching every supplied filter, by trading name. */
    @Query(value = VIEW + FILTERS + "ORDER BY m.tradingName ASC, m.id ASC",
            countQuery = "SELECT COUNT(m) FROM Merchant m " + FILTERS)
    Page<MerchantConfigDto> findViews(@Param("search") String search,
                                      @Param("merchantCode") String merchantCode,
                                      @Param("organisationId") Long organisationId,
                                      @Param("identityStatus") String identityStatus,
                                      @Param("countryId") Short countryId,
                                      Pageable pageable);

    /** One merchant, soft-deleted or not, so an admin can still see a removed merchant by id. */
    @Query(VIEW + "WHERE m.id = :id")
    Optional<MerchantConfigDto> findViewById(@Param("id") Long id);
}
