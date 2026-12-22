package com.stride.payout.model;

import com.stride.payout.enums.PaymentProviderStatus;
import com.stride.shared.model.StatusEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Provider catalog entry linked from a payout account. Its code selects the dispatch adapter and
 * method handler; an ACTIVE catalog row alone does not imply that code is implemented.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "payment_provider")
public class PaymentProvider extends StatusEntity<PaymentProviderStatus> {
    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    @Column(name = "provider_type", nullable = false)
    private String providerType;
    @Column(name = "country_id", nullable = false)
    private Short countryId;
}
