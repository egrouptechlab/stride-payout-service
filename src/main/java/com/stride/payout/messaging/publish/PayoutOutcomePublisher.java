package com.stride.payout.messaging.publish;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.config.PayoutNotificationConfig;
import com.stride.payout.enums.MerchantWebhookStatus;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantWebhook;
import com.stride.payout.model.MerchantWebhookEndpoint;
import com.stride.payout.model.Payout;
import com.stride.payout.util.PayoutEventPayloads;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantWebhookEndpointRepository;
import com.stride.payout.repository.MerchantWebhookRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Raises a Finance event for terminal success or failure, a merchant Communication request for
 * success only, and a merchant {@code PAYOUTS} webhook (queued to {@code merchant_webhook}, not
 * RabbitMQ) for both. Callers invoke this while changing payout state, in the same transaction;
 * {@link PayoutMessagePublisher} sends the Finance/Communication payloads to RabbitMQ after that
 * transaction commits, while the webhook row is delivered separately by the scheduled sender.
 * Unknown outcomes do not publish a final result.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PayoutOutcomePublisher {
    public static final String FINANCE_EVENT = "finance.payout.result.v1";
    public static final String COMMUNICATION_REQUESTED_EVENT = "communication.requested";
    public static final String MERCHANT_WEBHOOK_EVENT_GROUP = "PAYOUTS";
    public static final String PAYOUT_SUCCESS_WEBHOOK_EVENT = "PAYOUT_SUCCESS";
    public static final String PAYOUT_FAILED_WEBHOOK_EVENT = "PAYOUT_FAILED";

    private final PayoutOutboxWriter outbox;
    private final MerchantRepository merchants;
    private final PayoutChargeRepository charges;
    private final PayoutNotificationConfig notificationConfig;
    private final MerchantWebhookEndpointRepository endpoints;
    private final MerchantWebhookRepository webhooks;
    private final ObjectMapper json;
    private final Clock clock;

    /**
     * Raises the Finance result for SUCCESS or FAILED payouts, a merchant webhook for both, and a
     * merchant Communication notification for SUCCESS only. Payout reports to Finance only; it
     * does not tell Collection, which learns a refund's outcome from Finance. Consumers
     * deduplicate by public ID and status.
     */
    public void publishFinalResult(Payout payout) {
        if (payout.getStatus() != PayoutStatus.SUCCESS && payout.getStatus() != PayoutStatus.FAILED) {
            return;
        }
        String key = payout.getPublicId() + ":" + payout.getStatus();
        Merchant merchant = merchants.findById(payout.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("payout merchant missing for Finance and Communication results"));
        writeFinanceResult(payout, merchant, key);
        writeMerchantWebhook(payout, key);
        if (payout.getStatus() == PayoutStatus.SUCCESS) {
            writeCommunicationRequest(payout, merchant, key);
        }
        log.info("[Payout][ResultPublished] Final result published. payoutId={}, status={}, key={}",
                payout.getId(), payout.getStatus(), key);
    }

    private void writeFinanceResult(Payout payout, Merchant merchant, String key) {
        outbox.write(PayoutMessageEvent.builder().eventType(FINANCE_EVENT).businessKey(key)
                .payload(PayoutEventPayloads.buildFinanceResult(payout, merchant.getOrganisationId(),
                        charges.findByPayoutIdOrderByIdAsc(payout.getId())))
                .build());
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

    private void writeMerchantWebhook(Payout payout, String key) {
        MerchantWebhookEndpoint endpoint = endpoints
                .findByMerchantIdAndEventGroup(payout.getMerchantId(), MERCHANT_WEBHOOK_EVENT_GROUP)
                .filter(e -> ACTIVE_STATUS.equals(e.getStatus()))
                .orElse(null);
        if (endpoint == null) {
            log.info("[Payout][WebhookSkipped] no active PAYOUTS endpoint, webhook not queued: payoutId={}, merchantId={}",
                    payout.getId(), payout.getMerchantId());
            return;
        }
        String eventType = payout.getStatus() == PayoutStatus.SUCCESS
                ? PAYOUT_SUCCESS_WEBHOOK_EVENT
                : PAYOUT_FAILED_WEBHOOK_EVENT;
        MerchantWebhook webhook = new MerchantWebhook();
        webhook.setEndpointId(endpoint.getId());
        webhook.setEventType(eventType);
        webhook.setIdempotencyKey(key);
        webhook.setPayoutId(payout.getId());
        webhook.setStatus(MerchantWebhookStatus.PENDING);
        webhook.setStatusDescription(MerchantWebhookStatus.PENDING.getDescription());
        webhook.setNextAttemptAt(LocalDateTime.now(clock));
        webhook.setPayload(serializeEnvelope(key, eventType, PayoutEventPayloads.buildMerchantWebhookPayload(payout)));
        MerchantWebhook saved = webhooks.save(webhook);
        log.info("[Payout][WebhookQueued] merchant webhook queued: payoutId={}, webhookId={}, eventType={}",
                payout.getId(), saved.getId(), eventType);
    }

    private String serializeEnvelope(String eventId, String eventType, Map<String, Object> data) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("event", eventType);
        envelope.put("payload", Map.of("data", data));
        try {
            return json.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("merchant payout webhook payload cannot be serialized", e);
        }
    }
}
