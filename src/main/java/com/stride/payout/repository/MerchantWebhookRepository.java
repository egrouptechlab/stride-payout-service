package com.stride.payout.repository;

import com.stride.payout.model.MerchantWebhook;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accesses persisted merchant webhook deliveries. Each row identifies its endpoint, payload,
 * idempotency key, and next attempt independently of the payout result event publisher.
 */
public interface MerchantWebhookRepository extends JpaRepository<MerchantWebhook, Long> {
}
