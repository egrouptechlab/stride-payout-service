package com.stride.payout.messaging.publish;

import com.stride.payout.config.PayoutNotificationConfig;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.util.PayoutEventPayloads;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Raises a Finance event for terminal success or failure, and a merchant Communication request
 * for success only. Callers invoke this while changing payout state, in the same transaction;
 * {@link PayoutMessagePublisher} sends the payloads to RabbitMQ after that transaction commits.
 * Unknown outcomes do not publish a final result.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutOutcomePublisher {
    public static final String FINANCE_EVENT = "finance.payout.result.v1";
    public static final String COMMUNICATION_REQUESTED_EVENT = "communication.requested";

    private final PayoutOutboxWriter outbox;
    private final MerchantRepository merchants;
    private final PayoutChargeRepository charges;
    private final PayoutNotificationConfig notificationConfig;

    /**
     * Raises the Finance result for SUCCESS or FAILED payouts, and a merchant notification for
     * SUCCESS only. Payout reports to Finance only; it does not tell Collection, which learns a
     * refund's outcome from Finance. Consumers deduplicate by public ID and status.
     */
    public void publishFinalResult(Payout payout) {
        if (payout.getStatus() != PayoutStatus.SUCCESS && payout.getStatus() != PayoutStatus.FAILED) {
            return;
        }
        String key = payout.getPublicId() + ":" + payout.getStatus();
        Merchant merchant = merchants.findById(payout.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("payout merchant missing for Finance and Communication results"));
        writeFinanceResult(payout, merchant, key);
        if (payout.getStatus() == PayoutStatus.SUCCESS) {
            writeCommunicationRequest(payout, merchant, key);
        }
        log.info("[Payout][ResultPublished] Final result published. payoutId={}, status={}, key={}",
                payout.getId(), payout.getStatus(), key);
    }

    private void writeFinanceResult(Payout payout, Merchant merchant, String key) {
        outbox.write(PayoutMessageEvent.builder().eventType(FINANCE_EVENT).businessKey(key)
                .payload(PayoutEventPayloads.buildFinanceResult(payout, merchant.getOrganisationId(),
                        charges.findByPayoutIdOrderByIdAsc(payout.getId()))).build());
    }

    private void writeCommunicationRequest(Payout payout, Merchant merchant, String key) {
        if (!notificationConfig.isEnabled()) {
            return;
        }
        PayoutEventPayloads.buildCommunicationRequest(payout, merchant, notificationConfig.getSenderName())
                .ifPresentOrElse(
                        payload -> outbox.write(PayoutMessageEvent.builder().eventType(COMMUNICATION_REQUESTED_EVENT)
                                .businessKey(key).payload(payload).build()),
                        () -> log.warn("[Payout][CommunicationSkipped] no recipient available for the merchant "
                                        + "notification; it will not be sent. payoutId={}, destinationType={}",
                                payout.getId(), payout.getDestinationType()));
    }
}
