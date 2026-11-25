package com.stride.payout.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * Inbox entry for a provider callback, including one received before its attempt can be found.
 * The raw payload is hashed for deduplication; {@code payload} stores a normalized JSON summary.
 * An unmatched entry is replayed after the provider correlation ID is saved.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "provider_payout_callback")
public class ProviderPayoutCallback {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "payout_account_id", nullable = false)
    private Long payoutAccountId;
    @Column(name = "message_type", nullable = false)
    private String messageType;
    @Column(name = "provider_request_id")
    private String providerRequestId;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(name = "result_code")
    private String resultCode;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "nvarchar(max)")
    private String payload;
    @Column(name = "payload_sha256", nullable = false, columnDefinition = "binary(32)")
    private byte[] payloadSha256;
    @Column(name = "payout_id")
    private Long payoutId;
    @Column(nullable = false)
    private String decision;
    @Column(name = "reason_code")
    private String reasonCode;
}
