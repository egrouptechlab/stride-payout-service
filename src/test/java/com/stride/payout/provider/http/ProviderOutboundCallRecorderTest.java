package com.stride.payout.provider.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.model.ProviderOutboundCall;
import com.stride.payout.repository.ProviderOutboundCallRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;

class ProviderOutboundCallRecorderTest {
    private final ProviderOutboundCallRepository repository = mock(ProviderOutboundCallRepository.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private final ProviderOutboundCallRecorder recorder =
            new ProviderOutboundCallRecorder(repository, transactionManager);

    @Test
    void recordsTheRequestAndResponse() {
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{\"req\":1}", 200, "{\"ok\":true}");
        ArgumentCaptor<ProviderOutboundCall> captor = ArgumentCaptor.forClass(ProviderOutboundCall.class);
        verify(repository).saveAndFlush(captor.capture());
        ProviderOutboundCall saved = captor.getValue();
        assertThat(saved.getProvider()).isEqualTo("daraja-b2c");
        assertThat(saved.getOperation()).isEqualTo("Daraja B2C payment");
        assertThat(saved.getPayoutId()).isEqualTo(7L);
        assertThat(saved.getRequestBody()).isEqualTo("{\"req\":1}");
        assertThat(saved.getResponseStatus()).isEqualTo(200);
        assertThat(saved.getResponseBody()).isEqualTo("{\"ok\":true}");
    }

    @Test
    void recordsACallWithNoResolvedPayoutIdAsNull() {
        recorder.record("daraja-b2c", "Daraja B2C payment", null, "{\"req\":1}", 200, "{\"ok\":true}");
        ArgumentCaptor<ProviderOutboundCall> captor = ArgumentCaptor.forClass(ProviderOutboundCall.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getPayoutId()).isNull();
    }

    @Test
    void recordsATransportFailureWithNullResponseFields() {
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{\"req\":1}", null, null);
        ArgumentCaptor<ProviderOutboundCall> captor = ArgumentCaptor.forClass(ProviderOutboundCall.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getResponseStatus()).isNull();
        assertThat(captor.getValue().getResponseBody()).isNull();
    }

    @Test
    void aSaveFailureIsSwallowed() {
        when(repository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("down"));
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{}", 200, "{}"); // must not throw
    }

    @Test
    void aFailureToEvenBeginTheTransactionIsSwallowed() {
        when(transactionManager.getTransaction(any())).thenThrow(new CannotCreateTransactionException("pool exhausted"));
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{}", 200, "{}"); // must not throw
        verifyNoInteractions(repository);
    }
}
