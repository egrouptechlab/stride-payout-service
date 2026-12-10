package com.stride.payout.messaging.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.config.PayoutNotificationConfig;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PayoutOutcomePublisherTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC);

    @Mock PayoutOutboxWriter outbox;
    @Mock MerchantRepository merchants;
    @Mock PayoutChargeRepository charges;
    @Mock MerchantWebhookEndpointRepository endpoints;
    @Mock MerchantWebhookRepository webhooks;

    PayoutNotificationConfig notificationConfig;
    ObjectMapper json;
    PayoutOutcomePublisher publisher;

    @BeforeEach
    void setUp() {
        notificationConfig = new PayoutNotificationConfig();
        json = new ObjectMapper();
        publisher = new PayoutOutcomePublisher(outbox, merchants, charges, notificationConfig,
                endpoints, webhooks, json, CLOCK);
        lenient().when(merchants.findById(any())).thenReturn(Optional.of(new Merchant()));
        lenient().when(charges.findByPayoutIdOrderByIdAsc(any())).thenReturn(List.of());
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
        return payout;
    }

    private MerchantWebhookEndpoint activeEndpoint() {
        MerchantWebhookEndpoint endpoint = new MerchantWebhookEndpoint();
        endpoint.setId(9L);
        endpoint.setStatus("ACTIVE");
        return endpoint;
    }

    @Test
    void nonTerminalStatusQueuesNoWebhookAndWritesNothing() {
        publisher.publishFinalResult(payout(PayoutStatus.SUBMITTED));

        verifyNoInteractions(outbox, webhooks);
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
        inactive.setStatus("INACTIVE");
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
        assertThat(saved.getEndpointId()).isEqualTo(9L);
        assertThat(saved.getEventType()).isEqualTo("PAYOUT_SUCCESS");
        assertThat(saved.getIdempotencyKey()).isEqualTo(payout.getPublicId() + ":SUCCESS");
        assertThat(saved.getPayoutId()).isEqualTo(1L);
        assertThat(saved.getStatus()).isEqualTo(MerchantWebhookStatus.PENDING);
        assertThat(saved.getNextAttemptAt()).isEqualTo(LocalDateTime.now(CLOCK));
        assertThat(saved.getPayload()).contains("\"event\":\"PAYOUT_SUCCESS\"", "PTX-1");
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
        assertThat(saved.getPayload()).contains("INSUFFICIENT_FUNDS");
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
}
