package com.stride.payout.repository;

import com.stride.payout.model.MerchantWebhookEndpoint;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Finds configured webhook destinations for a merchant and event group. Selection is scoped to
 * the merchant so another organisation's endpoint cannot receive its payout events.
 */
@Repository
public interface MerchantWebhookEndpointRepository extends JpaRepository<MerchantWebhookEndpoint, Long> {

    List<MerchantWebhookEndpoint> findByMerchantId(Long merchantId);

    Optional<MerchantWebhookEndpoint> findByMerchantIdAndEventGroup(Long merchantId, String eventGroup);
}
