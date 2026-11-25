package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Stores the destination for a merchant's webhooks, grouped by event type.
 * {@code signing_secret_ref} is a pointer into the secret store, never the secret itself.
 * {@code created_by}/{@code updated_by} stay {@code null} for every dashboard-created row — the
 * dashboard's own calls carry no per-user identity, by design.
 */
@Getter
@Setter
@Entity
@Table(name = "merchant_webhook_endpoint")
@NoArgsConstructor
public class MerchantWebhookEndpoint extends BaseEntity {

    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;

    @Column(name = "event_group", nullable = false)
    private String eventGroup;

    @Column(nullable = false)
    private String url;

    @Column(name = "signing_secret_ref")
    private String signingSecretRef;

    @Column(nullable = false)
    private String status;
}
