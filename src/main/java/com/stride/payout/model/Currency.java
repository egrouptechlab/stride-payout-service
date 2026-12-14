package com.stride.payout.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

/**
 * Payout's own copy of currency reference data — {@code id} is identity's own currency id,
 * copied in when the row was seeded, never locally generated. The dashboard API writes only
 * {@code is_deleted}; there is no {@code is_enabled} column here, unlike
 * {@link Country}.
 */
@Entity
@Table(name = "currency")
@Getter
@Setter
@NoArgsConstructor
public class Currency {

    @Id
    private Short id;

    @Column(name = "currency_code", nullable = false, columnDefinition = "char(3)")
    private String currencyCode;

    @Column(name = "numeric_code", nullable = false, columnDefinition = "char(3)")
    private String numericCode;

    @Column(nullable = false)
    private String name;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;
}
