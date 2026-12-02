package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;

import com.stride.payout.enums.PaidBy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Which {@code charge_type} applies to a merchant's service, under which {@code fee_plan}, who
 * pays it and for which window. Effective-dated: a change is a new row, never
 * an edit of an old one — there is no update operation on this entity.
 * {@code created_by}/{@code updated_by} stay {@code null} for every dashboard-created row — the
 * dashboard's own calls carry no per-user identity, by the accepted design tradeoff
 * ({@code DashboardApiKeyFilter}).
 */
@Getter
@Setter
@Entity
@Table(name = "merchant_service_charge")
@NoArgsConstructor
public class MerchantServiceCharge extends BaseEntity {

    @Column(name = "merchant_service_id", nullable = false)
    private Long merchantServiceId;

    @Column(name = "charge_type_id", nullable = false)
    private Long chargeTypeId;

    @Column(name = "fee_plan_id", nullable = false)
    private Long feePlanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_by", nullable = false)
    private PaidBy paidBy;

    @Column(name = "payee_ref")
    private String payeeRef;

    @Column(name = "effective_from", nullable = false)
    private LocalDateTime effectiveFrom;

    @Column(name = "effective_to")
    private LocalDateTime effectiveTo;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "updated_by")
    private Long updatedBy;
}
