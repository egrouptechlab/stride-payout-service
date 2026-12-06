package com.stride.payout.service.webhook;

import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Posts one merchant webhook payload as-is. Delivery is unsigned: this codebase has no vault
 * integration, so there is no secret to sign the body with.
 */
@Slf4j
@RequiredArgsConstructor
public class MerchantWebhookDeliveryAdapter {
    private static final String IDEMPOTENCY_KEY_HEADER = "X-PSP-Idempotency-Key";
    private static final String EVENT_TYPE_HEADER = "X-PSP-Event-Type";
    private static final String TIMESTAMP_HEADER = "X-PSP-Timestamp";
    private static final String TRANSPORT_FAILURE_MESSAGE = "Delivery failed before a response was received.";

    private final Clock clock;
    private final RestClient restClient;

    /** Never throws: a timeout or transport error is reported as a result, not an exception. */
    public WebhookDeliveryResult deliver(ClaimedWebhook claim) {
        long startedAt = clock.millis();
        try (var ignored = MDC.putCloseable("webhookId", String.valueOf(claim.getWebhookId()))) {
            var response = restClient.post().uri(claim.getEndpointUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(IDEMPOTENCY_KEY_HEADER, claim.getIdempotencyKey())
                    .header(EVENT_TYPE_HEADER, claim.getEventType())
                    .header(TIMESTAMP_HEADER, Instant.now(clock).toString())
                    .body(claim.getPayload())
                    .retrieve()
                    .toBodilessEntity();
            return WebhookDeliveryResult.builder()
                    .httpStatus((short) response.getStatusCode().value())
                    .responseMs(elapsedMillisSince(startedAt))
                    .build();
        } catch (RestClientResponseException e) {
            return WebhookDeliveryResult.builder()
                    .httpStatus((short) e.getStatusCode().value())
                    .responseMs(elapsedMillisSince(startedAt))
                    .errorMessage(e.getStatusText())
                    .build();
        } catch (RestClientException e) {
            log.warn("[Webhook][Delivery] webhook not delivered, no HTTP response: webhookId={}, errorType={}",
                    claim.getWebhookId(), e.getClass().getSimpleName());
            return WebhookDeliveryResult.builder()
                    .responseMs(elapsedMillisSince(startedAt))
                    .errorMessage(TRANSPORT_FAILURE_MESSAGE)
                    .build();
        }
    }

    private int elapsedMillisSince(long startedAt) {
        return (int) (clock.millis() - startedAt);
    }

}
