package com.stride.payout.model;

import com.stride.payout.enums.FeeType;
import com.stride.shared.model.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A rate band of a {@link FeePlan}. Monetary values are whole units stored at scale two.
 * Configuration validates amount ranges and fee bounds before persistence; database checks
 * provide the corresponding storage constraints.
 */
@Getter
@Setter
@Entity
@Table(name = "fee_plan_tier")
@NoArgsConstructor
public class FeePlanTier extends BaseEntity {

    @Column(name = "fee_plan_id", nullable = false)
    private Long feePlanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "fee_type", nullable = false)
    private FeeType feeType;

    @Column(name = "min_amount", nullable = false)
    private BigDecimal minAmount;

    @Column(name = "max_amount")
    private BigDecimal maxAmount;

    @Column(name = "fixed_fee", nullable = false)
    private BigDecimal fixedFee;

    @Column(name = "fee_percent", nullable = false)
    private BigDecimal feePercent;

    @Column(name = "min_fee", nullable = false)
    private BigDecimal minFee;

    @Column(name = "max_fee")
    private BigDecimal maxFee;
}
