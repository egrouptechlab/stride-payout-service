package com.stride.payout.model;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.PayoutType;

import com.stride.shared.model.StatusEntity;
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
 * What a payment provider charges for one kind of send, effective-dated. The fee is priced from
 * {@code feePlanId}'s tiers and recorded against a {@code PROVIDER} charge type, so a persisted
 * charge line keeps its required charge type. Rows are never edited in place to change a rate: a
 * new row takes over when the old one ends.
 */
@Getter
@Setter
@Entity
@Table(name = "provider_tariff")
@NoArgsConstructor
public class ProviderTariff extends StatusEntity<ActiveStatus> {

    @Column(name = "payment_provider_id", nullable = false)
    private Long paymentProviderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payout_type", nullable = false)
    private PayoutType payoutType;

    @Column(name = "charge_type_id", nullable = false)
    private Long chargeTypeId;

    @Column(name = "fee_plan_id", nullable = false)
    private Long feePlanId;

    @Column(name = "effective_from", nullable = false)
    private LocalDateTime effectiveFrom;

    @Column(name = "effective_to")
    private LocalDateTime effectiveTo;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "updated_by")
    private Long updatedBy;
}
