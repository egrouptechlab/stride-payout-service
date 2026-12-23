package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Records one delivery attempt for a merchant webhook. Attempts are append-only so the sender can
 * inspect prior outcomes without rewriting delivery history.
 */
@Getter
@Setter
@Entity
@Table(name = "merchant_webhook_attempt")
public class MerchantWebhookAttempt extends BaseEntity {
    @Column(name = "merchant_webhook_id", nullable = false)
    private Long merchantWebhookId;

    @Column(name = "attempt_no", nullable = false)
    private Short attemptNo;

    @Column(name = "http_status")
    private Short httpStatus;

    @Column(name = "response_ms")
    private Integer responseMs;

    @Column(name = "error_message")
    private String errorMessage;

}
