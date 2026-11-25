package com.stride.payout.model;

import com.stride.payout.enums.MerchantWebhookStatus;
import com.stride.shared.model.BaseEntity;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Stored merchant webhook delivery for a payout or batch. The payload and idempotency key are
 * retained with endpoint and retry state so a sender can deliver the same event safely later.
 */
@Getter
@Setter
@Entity
@Table(name = "merchant_webhook")
public class MerchantWebhook extends BaseEntity {
    @Column(name = "endpoint_id", nullable = false)
    private Long endpointId;
    @Column(name = "event_type", nullable = false)
    private String eventType;
    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;
    @Column(name = "payout_id")
    private Long payoutId;
    @Column(name = "payout_batch_id")
    private Long payoutBatchId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "nvarchar(max)")
    private String payload;
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MerchantWebhookStatus status;
    @Column(name = "status_description")
    private String statusDescription;
}
