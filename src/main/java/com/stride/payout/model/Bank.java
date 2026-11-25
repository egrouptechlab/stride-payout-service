package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Bank directory entry used to validate and record a bank payout destination. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bank")
public class Bank extends BaseEntity {
    @Column(name = "bank_code", nullable = false)
    private String bankCode;
    @Column(nullable = false)
    private String status;
}
