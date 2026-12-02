package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Merchant service selected by the API service code or Collection's service ID. A new payout
 * requires ACTIVE status and an amount within this row's configured minimum and maximum.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "merchant_service")
public class MerchantService extends BaseEntity {
    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;
    @Column(name = "service_code", nullable = false)
    private String serviceCode;
    @Column(name = "min_amount", nullable = false)
    private BigDecimal minAmount;
    @Column(name = "max_amount", nullable = false)
    private BigDecimal maxAmount;
    @Column(name = "daily_limit", insertable = false, updatable = false)
    private BigDecimal dailyLimit;
    @Column(name = "approval_threshold", insertable = false, updatable = false)
    private BigDecimal approvalThreshold;
    @Column(nullable = false)
    private String status;
    @Column(name = "status_description", insertable = false, updatable = false)
    private String statusDescription;
}
