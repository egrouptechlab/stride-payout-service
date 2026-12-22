package com.stride.payout.model;

import com.stride.payout.enums.ActiveStatus;
import com.stride.shared.model.StatusEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Assignment of a payout source to a merchant. A request may use the source only while this
 * assignment and the underlying account are both ACTIVE.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "merchant_payout_account")
public class MerchantPayoutAccount extends StatusEntity<ActiveStatus> {
    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;
    @Column(name = "payout_account_id", nullable = false)
    private Long payoutAccountId;
}
