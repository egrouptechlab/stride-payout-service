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
import org.hibernate.annotations.CreationTimestamp;

/**
 * Every outbound provider request and its response, raw and unredacted. {@code payoutId} comes
 * from MDC at call time and is null when nothing has resolved one yet, same as a response's
 * {@code responseStatus}/{@code responseBody} are null when no response ever arrived.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "provider_outbound_call")
public class ProviderOutboundCall {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(nullable = false)
    private String provider;
    @Column(nullable = false)
    private String operation;
    @Column(name = "payout_id")
    private Long payoutId;
    @Column(name = "request_body", nullable = false, columnDefinition = "nvarchar(max)")
    private String requestBody;
    @Column(name = "response_status")
    private Integer responseStatus;
    @Column(name = "response_body", columnDefinition = "nvarchar(max)")
    private String responseBody;
}
