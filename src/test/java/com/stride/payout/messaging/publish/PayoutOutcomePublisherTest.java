package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.stride.payout.config.PayoutNotificationConfig;
import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.MerchantWebhookStatus;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantWebhook;
import com.stride.payout.model.MerchantWebhookEndpoint;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantWebhookEndpointRepository;
import com.stride.payout.repository.MerchantWebhookRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
class PayoutOutcomePublisherTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC);

    private final Logger logger = (Logger) LoggerFactory.getLogger(PayoutOutcomePublisher.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @Mock
    PayoutOutboxWriter outbox;
    @Mock
    MerchantRepository merchants;
    @Mock
    PayoutChargeRepository charges;
    @Mock
    MerchantWebhookEndpointRepository endpoints;
    @Mock
    MerchantWebhookRepository webhooks;

    PayoutNotificationConfig notificationConfig;
    ObjectMapper json;
    PayoutOutcomePublisher publisher;

    @BeforeEach
    void setUp() {
        logger.setLevel(Level.DEBUG);
        logs.start();
        logger.addAppender(logs);
        notificationConfig = new PayoutNotificationConfig();
        json = JsonMapper.builder().findAndAddModules().build();
        publisher = new PayoutOutcomePublisher(outbox, merchants, charges, notificationConfig,
                endpoints, webhooks, json, CLOCK);
        lenient().when(merchants.findById(any())).thenReturn(Optional.of(new Merchant()));
        lenient().when(charges.findByPayoutIdOrderByIdAsc(any())).thenReturn(List.of());
        lenient().when(webhooks.save(any(MerchantWebhook.class))).thenAnswer(invocation -> {
            MerchantWebhook saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });
    }

    @AfterEach
    void stopCapturingLogs() {
        logger.detachAppender(logs);
        logs.stop();
    }

    private String logMessages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
    }

    private Payout payout(PayoutStatus status) {
        Payout payout = new Payout();
        payout.setId(1L);
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantId(5L);
        payout.setMerchantTransactionReference("REF-1");
        payout.setAmount(new BigDecimal("500.00"));
        payout.setCustomerCharges(BigDecimal.ZERO);
        payout.setMerchantCharges(BigDecimal.ZERO);
        payout.setCurrency("KES");
        payout.setStatus(status);
        payout.setCompletedAt(LocalDateTime.of(2026, 12, 10, 9, 0));
        return payout;
    }

    private MerchantWebhookEndpoint activeEndpoint() {
        MerchantWebhookEndpoint endpoint = new MerchantWebhookEndpoint();
        endpoint.setId(9L);
        endpoint.setStatus(ActiveStatus.ACTIVE);
        return endpoint;
    }

    @Test
    void nonTerminalStatusQueuesNoWebhookAndWritesNothing() {
        publisher.publishFinalResult(payout(PayoutStatus.SUBMITTED));

        verifyNoInteractions(outbox, webhooks, endpoints, merchants);
    }

    @Test
    void successWithNoEndpointConfiguredSkipsWithoutSaving() {
        when(endpoints.findByMerchantIdAndEventGroup(5L, "PAYOUTS")).thenReturn(Optional.empty());

        publisher.publishFinalResult(payout(PayoutStatus.SUCCESS));

        verify(webhooks, never()).save(any());
    }

    @Test
    void successWithInactiveEndpointSkipsWithoutSaving() {
        MerchantWebhookEndpoint inactive = activeEndpoint();
        inactive.setStatus(ActiveStatus.INACTIVE);
        when(endpoints.findByMerchantIdAndEventGroup(5L, "PAYOUTS")).thenReturn(Optional.of(inactive));

        publisher.publishFinalResult(payout(PayoutStatus.SUCCESS));

        verify(webhooks, never()).save(any());
    }

    @Test
    void successWithActiveEndpointQueuesPayoutSuccessWebhook() {
        when(endpoints.findByMerchantIdAndEventGroup(5L, "PAYOUTS")).thenReturn(Optional.of(activeEndpoint()));
        Payout payout = payout(PayoutStatus.SUCCESS);
        payout.setProviderTransactionId("PTX-1");
        ArgumentCaptor<MerchantWebhook> captor = ArgumentCaptor.forClass(MerchantWebhook.class);

        publisher.publishFinalResult(payout);

        verify(webhooks).save(captor.capture());
        MerchantWebhook saved = captor.getValue();
        String key = payout.getPublicId() + ":SUCCESS";
        assertThat(saved.getEndpointId()).isEqualTo(9L);
        assertThat(saved.getEventType()).isEqualTo("PAYOUT_SUCCESS");
        assertThat(saved.getIdempotencyKey()).isEqualTo(key);
        assertThat(saved.getPayoutId()).isEqualTo(1L);
        assertThat(saved.getStatus()).isEqualTo(MerchantWebhookStatus.PENDING);
        assertThat(saved.getNextAttemptAt()).isEqualTo(LocalDateTime.now(CLOCK));

        JsonNode envelope = parse(saved.getPayload());
        assertThat(envelope.get("eventId").asText()).isEqualTo(key);
        assertThat(envelope.get("event").asText()).isEqualTo("PAYOUT_SUCCESS");
        JsonNode data = envelope.get("payload").get("data");
        assertThat(data.get("providerTransactionId").asText()).isEqualTo("PTX-1");
        assertThat(data.has("failureCode")).isFalse();
        assertThat(data.has("failureDescription")).isFalse();

        assertThat(logMessages()).contains("[Payout][WebhookQueued]", "webhookId=42");
    }

    @Test
    void failedWithActiveEndpointQueuesPayoutFailedWebhook() {
        when(endpoints.findByMerchantIdAndEventGroup(5L, "PAYOUTS")).thenReturn(Optional.of(activeEndpoint()));
        Payout payout = payout(PayoutStatus.FAILED);
        payout.setResultCode("INSUFFICIENT_FUNDS");
        ArgumentCaptor<MerchantWebhook> captor = ArgumentCaptor.forClass(MerchantWebhook.class);

        publisher.publishFinalResult(payout);

        verify(webhooks).save(captor.capture());
        MerchantWebhook saved = captor.getValue();
        assertThat(saved.getEventType()).isEqualTo("PAYOUT_FAILED");
        assertThat(saved.getIdempotencyKey()).isEqualTo(payout.getPublicId() + ":FAILED");

        JsonNode data = parse(saved.getPayload()).get("payload").get("data");
        assertThat(data.get("failureCode").asText()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(data.has("providerTransactionId")).isFalse();
    }

    @Test
    void successStillWritesFinanceAndCommunicationEventsAroundTheWebhookStep() {
        when(endpoints.findByMerchantIdAndEventGroup(5L, "PAYOUTS")).thenReturn(Optional.of(activeEndpoint()));
        notificationConfig.setEnabled(true);
        Payout payout = payout(PayoutStatus.SUCCESS);
        payout.setDestinationType("MOBILE_MONEY");
        payout.setDestinationAccount("254712345678");
        ArgumentCaptor<PayoutMessageEvent> captor = ArgumentCaptor.forClass(PayoutMessageEvent.class);

        publisher.publishFinalResult(payout);

        verify(outbox, times(2)).write(captor.capture());
        String key = payout.getPublicId() + ":SUCCESS";
        assertThat(captor.getAllValues())
                .extracting(PayoutMessageEvent::getEventType)
                .containsExactlyInAnyOrder(PayoutOutcomePublisher.FINANCE_EVENT, PayoutOutcomePublisher.COMMUNICATION_REQUESTED_EVENT);
        assertThat(captor.getAllValues()).allSatisfy(event -> assertThat(event.getBusinessKey()).isEqualTo(key));
    }

    @Test
    void failedStillWritesOnlyFinanceEventNoCommunication() {
        when(endpoints.findByMerchantIdAndEventGroup(5L, "PAYOUTS")).thenReturn(Optional.of(activeEndpoint()));
        notificationConfig.setEnabled(true);
        Payout payout = payout(PayoutStatus.FAILED);
        ArgumentCaptor<PayoutMessageEvent> captor = ArgumentCaptor.forClass(PayoutMessageEvent.class);

        publisher.publishFinalResult(payout);

        verify(outbox, times(1)).write(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo(PayoutOutcomePublisher.FINANCE_EVENT);
    }

    private JsonNode parse(String payload) {
        try {
            return json.readTree(payload);
        } catch (Exception e) {
            throw new AssertionError("saved webhook payload is not valid JSON: " + payload, e);
        }
    }
}
