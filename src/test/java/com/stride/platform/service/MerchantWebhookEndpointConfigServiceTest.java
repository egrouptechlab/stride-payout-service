package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.model.MerchantWebhookEndpoint;
import com.stride.payout.repository.MerchantWebhookEndpointRepository;
import com.stride.platform.dto.MerchantWebhookEndpointCreateRequest;
import com.stride.platform.dto.MerchantWebhookEndpointUpdateRequest;
import com.stride.platform.mapper.MerchantWebhookEndpointMapper;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * A merchant has at most one webhook endpoint per event group, so payout notifications for a group
 * go to exactly one URL. An endpoint never moves to another merchant or event group.
 */
class MerchantWebhookEndpointConfigServiceTest {
    private final MerchantWebhookEndpointRepository repository = mock(MerchantWebhookEndpointRepository.class);
    private final MerchantWebhookEndpointConfigService service = new MerchantWebhookEndpointConfigService(repository, new MerchantWebhookEndpointMapper());

    @BeforeEach
    void saveReturnsWhatItWasGiven() {
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static MerchantWebhookEndpoint existingEndpoint() {
        MerchantWebhookEndpoint endpoint = new MerchantWebhookEndpoint();
        endpoint.setId(11L);
        endpoint.setMerchantId(5L);
        endpoint.setEventGroup("PAYOUT");
        endpoint.setUrl("https://merchant.test/old");
        endpoint.setSigningSecretRef("secret-v1");
        endpoint.setStatus(ActiveStatus.ACTIVE);
        return endpoint;
    }

    private static MerchantWebhookEndpointCreateRequest createRequest() {
        return MerchantWebhookEndpointCreateRequest.builder().eventGroup("PAYOUT")
                .url("https://merchant.test/hook").signingSecretRef("secret-v1").build();
    }

    @Nested
    @DisplayName("Creating an endpoint saves the first one for a merchant's event group as ACTIVE and refuses a second")
    class Create {
        @Test
        void theFirstEndpointForAnEventGroupIsSavedActive() {
            when(repository.findByMerchantIdAndEventGroup(5L, "PAYOUT")).thenReturn(Optional.empty());

            service.create(5L, createRequest());

            ArgumentCaptor<MerchantWebhookEndpoint> saved = ArgumentCaptor.forClass(MerchantWebhookEndpoint.class);
            verify(repository).save(saved.capture());
            assertThat(saved.getValue().getMerchantId()).isEqualTo(5L);
            assertThat(saved.getValue().getEventGroup()).isEqualTo("PAYOUT");
            assertThat(saved.getValue().getUrl()).isEqualTo("https://merchant.test/hook");
            assertThat(saved.getValue().getStatus()).isEqualTo(ActiveStatus.ACTIVE);
            assertThat(saved.getValue().getStatusDescription()).isEqualTo(ActiveStatus.ACTIVE.description());
        }

        @Test
        void aSecondEndpointForTheSameEventGroupIsADuplicateAndNothingIsSaved() {
            when(repository.findByMerchantIdAndEventGroup(5L, "PAYOUT")).thenReturn(Optional.of(existingEndpoint()));

            assertThatThrownBy(() -> service.create(5L, createRequest()))
                    .isInstanceOf(DuplicateRecordException.class).hasMessageContaining("PAYOUT");
            verify(repository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("Updating an endpoint changes its URL, secret and status but never its merchant or event group, and an unknown id is not found")
    class Update {
        @Test
        void anUpdateNeverMovesTheEndpoint() {
            when(repository.findById(11L)).thenReturn(Optional.of(existingEndpoint()));

            service.update(11L, MerchantWebhookEndpointUpdateRequest.builder().url("https://merchant.test/new")
                    .signingSecretRef("secret-v2").status(ActiveStatus.INACTIVE).build());

            ArgumentCaptor<MerchantWebhookEndpoint> saved = ArgumentCaptor.forClass(MerchantWebhookEndpoint.class);
            verify(repository).save(saved.capture());
            assertThat(saved.getValue().getMerchantId()).isEqualTo(5L);
            assertThat(saved.getValue().getEventGroup()).isEqualTo("PAYOUT");
            assertThat(saved.getValue().getUrl()).isEqualTo("https://merchant.test/new");
            assertThat(saved.getValue().getSigningSecretRef()).isEqualTo("secret-v2");
            assertThat(saved.getValue().getStatus()).isEqualTo(ActiveStatus.INACTIVE);
            assertThat(saved.getValue().getStatusDescription()).isEqualTo(ActiveStatus.INACTIVE.description());
        }

        @Test
        void anUnknownIdIsMissingAndNothingIsSaved() {
            when(repository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.update(99L, MerchantWebhookEndpointUpdateRequest.builder().build()))
                    .isInstanceOf(MissingRecordException.class);
            verify(repository, never()).save(any());
        }
    }
}
