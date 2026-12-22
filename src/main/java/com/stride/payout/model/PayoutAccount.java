package com.stride.payout.model;

import com.stride.payout.enums.PayoutAccountStatus;
import com.stride.shared.model.StatusEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Configured source of funds for provider dispatch. Eligibility checks its status and currency;
 * the method handler checks its account type before the identifier is sent to the provider.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "payout_account")
public class PayoutAccount extends StatusEntity<PayoutAccountStatus> {
    @Column(name = "payment_provider_id", nullable = false)
    private Long paymentProviderId;
    @Column(name = "account_type", nullable = false)
    private String accountType;
    @Column(nullable = false)
    private String identifier;
    @Column(nullable = false)
    private String name;
    @Column(name = "currency_id", nullable = false)
    private Short currencyId;
}
