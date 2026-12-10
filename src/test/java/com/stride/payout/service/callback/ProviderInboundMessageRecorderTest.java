package com.stride.payout.service.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.model.ProviderInboundMessage;
import com.stride.payout.repository.ProviderInboundMessageRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;

class ProviderInboundMessageRecorderTest {
    private final ProviderInboundMessageRepository repository = mock(ProviderInboundMessageRepository.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private final ProviderInboundMessageRecorder recorder =
            new ProviderInboundMessageRecorder(repository, transactionManager);

    @Test
    void recordsTheRawBodyUnconditionallyAndReturnsTheNewRowId() {
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> {
            ProviderInboundMessage saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });
        Long id = recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", "{not valid json");
        assertThat(id).isEqualTo(42L);
        ArgumentCaptor<ProviderInboundMessage> captor = ArgumentCaptor.forClass(ProviderInboundMessage.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getProvider()).isEqualTo("SAF_KE");
        assertThat(captor.getValue().getOperation()).isEqualTo("Daraja B2C callback");
        assertThat(captor.getValue().getRawBody()).isEqualTo("{not valid json");
        assertThat(captor.getValue().getPayoutId()).isNull();
    }

    @Test
    void aSaveFailureIsSwallowedAndReturnsNull() {
        when(repository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("down"));
        Long id = recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", "body");
        assertThat(id).isNull();
    }

    @Test
    void aFailureToEvenBeginTheTransactionIsSwallowedAndReturnsNull() {
        when(transactionManager.getTransaction(any())).thenThrow(new CannotCreateTransactionException("pool exhausted"));
        Long id = recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", "body");
        assertThat(id).isNull();
        verifyNoInteractions(repository);
    }

    @Test
    void linksAnExistingRowToItsResolvedPayout() {
        recorder.linkToPayout(42L, 7L);
        verify(repository).updatePayoutId(42L, 7L);
    }

    @Test
    void linkToPayoutIsANoOpWhenThereWasNoRowToLink() {
        recorder.linkToPayout(null, 7L);
        verifyNoInteractions(repository);
    }

    @Test
    void aLinkFailureIsSwallowed() {
        doThrow(new DataAccessResourceFailureException("down")).when(repository).updatePayoutId(42L, 7L);
        recorder.linkToPayout(42L, 7L); // must not throw
    }

    @Test
    void aLinkFailureToBeginTheTransactionIsSwallowed() {
        when(transactionManager.getTransaction(any())).thenThrow(new CannotCreateTransactionException("pool exhausted"));
        recorder.linkToPayout(42L, 7L); // must not throw
        verifyNoInteractions(repository);
    }
}
