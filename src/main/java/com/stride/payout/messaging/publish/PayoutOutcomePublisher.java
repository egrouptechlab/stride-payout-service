package com.stride.payout.messaging.publish;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import com.stride.payout.util.PayoutEventPayloads;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Raises separate Finance and Notification events only for terminal success or failure. Callers
 * invoke this while changing payout state; {@link PayoutMessagePublisher} sends the payloads to
 * RabbitMQ after that transaction commits. Unknown outcomes do not publish a final result.
 */
@Component
@RequiredArgsConstructor
public class PayoutOutcomePublisher {
    public static final String FINANCE_EVENT = "finance.payout.result.v1";
    public static final String NOTIFICATION_EVENT = "notification.payout.result.v1";
    public static final String COLLECTION_EVENT = "payout.result_reported";

    private final ApplicationEventPublisher events;
    private final MerchantRepository merchants;
    private final PayoutChargeRepository charges;

    /**
     * Raises Finance and Notification results for SUCCESS or FAILED payouts, plus a Collection
     * result for a system-origin suspense refund. Consumers deduplicate by public ID and status.
     */
    public void publishFinalResult(Payout payout) {
        if (payout.getStatus() != PayoutStatus.SUCCESS && payout.getStatus() != PayoutStatus.FAILED) {
            return;
        }
        String key = payout.getPublicId() + ":" + payout.getStatus();
        Long organisationId = merchants.findById(payout.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("payout merchant missing for Finance result"))
                .getOrganisationId();
        events.publishEvent(PayoutMessageEvent.builder().eventType(FINANCE_EVENT).businessKey(key)
                .payload(PayoutEventPayloads.finance(payout, organisationId,
                        charges.findByPayoutIdOrderByIdAsc(payout.getId()))).build());
        events.publishEvent(PayoutMessageEvent.builder().eventType(NOTIFICATION_EVENT).businessKey(key)
                .payload(PayoutEventPayloads.notification(payout)).build());
        if ("SYSTEM".equals(payout.getChannel()) && payout.getMerchantTransactionReference() != null
                && payout.getMerchantTransactionReference().startsWith("suspense_case:")) {
            events.publishEvent(PayoutMessageEvent.builder().eventType(COLLECTION_EVENT).businessKey(key)
                    .payload(collectionResult(payout)).build());
        }
    }

    private CollectionPayoutResult collectionResult(Payout payout) {
        CollectionPayoutResult result = new CollectionPayoutResult();
        result.setPayoutId(payout.getPublicId());
        result.setOriginReference(payout.getMerchantTransactionReference());
        result.setStatus(payout.getStatus());
        result.setProviderTransactionId(payout.getProviderTransactionId());
        result.setFailureCode(payout.getResultCode());
        return result;
    }
}
