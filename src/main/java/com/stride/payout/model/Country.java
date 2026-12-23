package com.stride.payout.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Payout's own copy of country reference data — {@code id} is identity's own country id,
 * copied in when the row was seeded, never locally generated. The dashboard API writes only
 * {@code is_enabled}; every other column stays as seeded. Only the columns
 * Payout actually reads or exposes are mapped here.
 */
@Entity
@Table(name = "country")
@Getter
@Setter
@NoArgsConstructor
public class Country {

    @Id
    private Short id;

    @Column(name = "country_code", nullable = false, columnDefinition = "char(2)")
    private String countryCode;

    @Column(name = "alpha3_code", nullable = false, columnDefinition = "char(3)")
    private String alpha3Code;

    @Column(name = "numeric_code", nullable = false, columnDefinition = "char(3)")
    private String numericCode;

    @Column(nullable = false)
    private String name;

    @Column(name = "dial_code", nullable = false)
    private String dialCode;

    @Column(name = "national_number_length", nullable = false)
    private Byte nationalNumberLength;

    @Column(name = "currency_id", nullable = false)
    private Short currencyId;

    @Column(name = "is_enabled", nullable = false)
    private boolean enabled;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
