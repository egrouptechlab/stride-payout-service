package com.stride.payout.model;

import com.stride.shared.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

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
public class ProviderOutboundCall extends BaseEntity {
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
