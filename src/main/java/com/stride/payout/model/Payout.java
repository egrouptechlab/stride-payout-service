package com.stride.payout.model;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.shared.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Merchant payout and its current provider outcome. The merchant and origin reference identify
 * one request for replay checks, while the public UUID is returned to API callers. A separate
 * {@link PayoutAttempt} retains each provider submission and callback correlation.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "payout_request")
public class Payout extends BaseEntity {
    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "public_id", nullable = false, columnDefinition = "binary(16)")
    private UUID publicId;
    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;
    @Column(name = "merchant_service_id", nullable = false)
    private Long merchantServiceId;
    @Column(name = "merchant_transaction_reference", nullable = false)
    private String merchantTransactionReference;
    @Column(name = "request_sha256", columnDefinition = "binary(32)")
    private byte[] requestSha256;
    @Column(name = "payout_account_id", nullable = false)
    private Long payoutAccountId;
    @Column(name = "destination_type", nullable = false)
    private String destinationType;
    @Column(name = "destination_account", nullable = false)
    private String destinationAccount;
    @Column(name = "recipient_name")
    private String recipientName;
    @Column(name = "destination_reference")
    private String destinationReference;
    @Column(name = "bank_id")
    private Long bankId;
    @Column(name = "verified_name")
    private String verifiedName;
    @Column(nullable = false)
    private BigDecimal amount;
    @Column(name = "customer_charges", nullable = false)
    private BigDecimal customerCharges;
    @Column(name = "merchant_charges", nullable = false)
    private BigDecimal merchantCharges;
    @Column(nullable = false, columnDefinition = "char(3)")
    private String currency;
    private String description;
    @Column(name = "payment_purpose", nullable = false)
    private String paymentPurpose;
    private String deliveryMethod;
    @Column(nullable = false)
    private String channel;
    @Column
    private String method;
    @Column(name = "provider_request_id")
    private String providerRequestId;
    @Column(name = "provider_transaction_id")
    private String providerTransactionId;
    @Column(name = "result_code")
    private String resultCode;
    @Column(name = "result_description")
    private String resultDescription;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PayoutStatus status;
    @Column(name = "status_description")
    private String statusDescription;
    @Enumerated(EnumType.STRING)
    @Column(name = "payout_type", nullable = false)
    private PayoutType payoutType = PayoutType.PAYOUT;
}
