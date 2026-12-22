package com.stride.payout.model;

import com.stride.payout.enums.FeePlanStatus;

import com.stride.shared.model.StatusEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Named fee plan for one currency. Its tiers define the actual rates; charge resolution selects
 * a plan through a merchant override or a charge type's mandatory default.
 */
@Getter
@Setter
@Entity
@Table(name = "fee_plan")
@NoArgsConstructor
public class FeePlan extends StatusEntity<FeePlanStatus> {

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "currency_id", nullable = false)
    private Short currencyId;

    /** Sets the status and keeps {@code statusDescription} as that status's fixed label. */
    public void applyStatus(FeePlanStatus status) {
        setStatus(status);
        setStatusDescription(status.description());
    }
}
