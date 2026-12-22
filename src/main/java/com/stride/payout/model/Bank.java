package com.stride.payout.model;

import com.stride.payout.enums.BankStatus;
import com.stride.shared.model.StatusEntity;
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
public class Bank extends StatusEntity<BankStatus> {
    @Column(name = "bank_code", nullable = false)
    private String bankCode;
}
