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
 * Every inbound provider callback body, captured unconditionally before any attempt to parse it,
 * so a callback that can't be understood is still on record. {@code payoutId} is filled in with a
 * best-effort update once normal processing resolves it; a callback whose correlation never
 * matches any attempt stays null forever.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "provider_inbound_message")
public class ProviderInboundMessage {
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
    @Column(name = "raw_body", nullable = false, columnDefinition = "nvarchar(max)")
    private String rawBody;
    @Column(name = "payout_id")
    private Long payoutId;
}
