package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;

import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.PaidBy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Charge catalog entry with calculation defaults and ledger classification.
 * Related charge types and fee plans are represented by IDs rather than JPA associations.
 */
@Getter
@Setter
@Entity
@Table(name = "charge_type")
@NoArgsConstructor
public class ChargeType extends BaseEntity {

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChargeCategory category;

    @Column(name = "ledger_account_code", nullable = false)
    private String ledgerAccountCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_base", nullable = false)
    private CalculationBase calculationBase;

    @Column(name = "base_charge_type_id")
    private Long baseChargeTypeId;

    @Column(name = "is_mandatory", nullable = false)
    private boolean mandatory;

    @Column(name = "default_fee_plan_id")
    private Long defaultFeePlanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_paid_by", nullable = false)
    private PaidBy defaultPaidBy;

    @Column(name = "sort_order", nullable = false)
    private Short sortOrder;

    @Column(nullable = false)
    private String status;
}
