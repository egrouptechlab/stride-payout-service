package com.stride.payout.messaging.publish;

import static com.stride.payout.constants.PayoutConstants.SUSPENSE_CASE_PREFIX;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import com.stride.payout.util.PayoutEventPayloads;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Raises separate Finance and Notification events only for terminal success or failure. Callers
 * invoke this while changing payout state, in the same transaction; {@link PayoutMessagePublisher}
 * sends the payloads to RabbitMQ after that transaction commits. Unknown outcomes do not publish a
 * final result.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutOutcomePublisher {
    public static final String FINANCE_EVENT = "finance.payout.result.v1";
    public static final String NOTIFICATION_EVENT = "notification.payout.result.v1";
    public static final String COLLECTION_EVENT = "payout.result_reported";

    private final PayoutOutboxWriter outbox;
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
        writeFinanceResult(payout, key);
        outbox.write(PayoutMessageEvent.builder().eventType(NOTIFICATION_EVENT).businessKey(key)
                .payload(PayoutEventPayloads.buildNotificationResult(payout)).build());
        List<String> eventTypes = new ArrayList<>(List.of(FINANCE_EVENT, NOTIFICATION_EVENT));
        if (isSuspenseRefund(payout)) {
            outbox.write(PayoutMessageEvent.builder().eventType(COLLECTION_EVENT).businessKey(key)
                    .payload(buildCollectionResult(payout)).build());
            eventTypes.add(COLLECTION_EVENT);
        }
        log.info("[Payout][ResultPublished] Final result published. payoutId={}, status={}, key={}, eventTypes={}",
                payout.getId(), payout.getStatus(), key, eventTypes);
    }

    private void writeFinanceResult(Payout payout, String key) {
        Long organisationId = merchants.findById(payout.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("payout merchant missing for Finance result"))
                .getOrganisationId();
        outbox.write(PayoutMessageEvent.builder().eventType(FINANCE_EVENT).businessKey(key)
                .payload(PayoutEventPayloads.buildFinanceResult(payout, organisationId,
                        charges.findByPayoutIdOrderByIdAsc(payout.getId()))).build());
    }

    private boolean isSuspenseRefund(Payout payout) {
        return "SYSTEM".equals(payout.getChannel()) && payout.getMerchantTransactionReference() != null
                && payout.getMerchantTransactionReference().startsWith(SUSPENSE_CASE_PREFIX);
    }

    private CollectionPayoutResult buildCollectionResult(Payout payout) {
        CollectionPayoutResult result = new CollectionPayoutResult();
        result.setPayoutId(payout.getPublicId());
        result.setOriginReference(payout.getMerchantTransactionReference());
        result.setStatus(payout.getStatus());
        result.setProviderTransactionId(payout.getProviderTransactionId());
        result.setFailureCode(payout.getResultCode());
        return result;
    }
}
