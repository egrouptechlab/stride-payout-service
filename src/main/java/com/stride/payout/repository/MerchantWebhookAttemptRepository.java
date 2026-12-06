package com.stride.payout.repository;

import com.stride.payout.model.MerchantWebhookAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

/** Append-only delivery history; one row per try, enforced by uq_merchant_webhook_attempt. */
public interface MerchantWebhookAttemptRepository extends JpaRepository<MerchantWebhookAttempt, Long> {

    int countByMerchantWebhookId(Long merchantWebhookId);
}
