package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

/**
 * Local copy of an identity organisation. Sync owns identity fields; dashboard configuration
 * owns only {@code merchantCode} and {@code industryMcc}.
 */
@Entity
@Table(name = "merchant")
@Getter
@Setter
@NoArgsConstructor
public class Merchant extends BaseEntity {

    @Column(name = "organisation_id", nullable = false, unique = true)
    private Long organisationId;

    @Column(name = "trading_name", nullable = false)
    private String tradingName;

    private String email;

    @Column(name = "country_id", nullable = false)
    private Short countryId;

    @Column(name = "identity_status", nullable = false)
    private String identityStatus;

    @Column(name = "merchant_code")
    private String merchantCode;

    @Column(name = "industry_mcc", columnDefinition = "char(4)")
    private String industryMcc;

    /** The single merchant Finance's system payouts (suspense reversals) are sent as; at most one row. */
    @Column(name = "is_system", nullable = false)
    private boolean system;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;
}
