package com.stride.payout.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

/**
 * Records one delivery attempt for a merchant webhook. Attempts are append-only so the sender can
 * inspect prior outcomes without rewriting delivery history.
 */
@Getter
@Setter
@Entity
@Table(name = "merchant_webhook_attempt")
public class MerchantWebhookAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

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

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
