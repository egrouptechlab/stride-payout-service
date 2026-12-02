package com.stride.payout.model;

import com.stride.payout.enums.PaidBy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

/**
 * Charge line calculated at payout creation. The row records the selected fee plan, calculation
 * base, payer, and ledger account so later configuration changes cannot rewrite that payout's
 * fee history or recipient amount.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "payout_charge")
public class PayoutCharge {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payout_id", nullable = false)
    private Long payoutId;

    @Column(name = "charge_type_id", nullable = false)
    private Long chargeTypeId;

    @Column(name = "merchant_service_charge_id")
    private Long merchantServiceChargeId;

    @Column(name = "fee_plan_id", nullable = false)
    private Long feePlanId;

    @Column(name = "base_amount", nullable = false)
    private BigDecimal baseAmount;

    @Column(nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_by", nullable = false)
    private PaidBy paidBy;

    @Column(name = "payee_ref")
    private String payeeRef;

    @Column(name = "ledger_account_code", nullable = false)
    private String ledgerAccountCode;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
