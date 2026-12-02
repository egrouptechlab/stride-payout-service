package com.stride.payout.controller.callback.safke;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.safke.callback.DarajaB2cCallbackAdapter;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DarajaB2cCallbackProcessorTest {
    private final DarajaB2cCallbackAdapter adapter = mock(DarajaB2cCallbackAdapter.class);
    private final PayoutCallbackService callbacks = mock(PayoutCallbackService.class);
    private final DarajaB2cCallbackProcessor processor = new DarajaB2cCallbackProcessor(adapter, callbacks);

    @Test
    void appliesASuccessfullyParsedResult() {
        ProviderCallbackResult result = mock(ProviderCallbackResult.class);
        when(adapter.result("body")).thenReturn(result);
        processor.process("body");
        verify(callbacks).receiveByCorrelation("body", result);
    }

    @Test
    void unparseableBodyIsDroppedWithoutReachingCallbacks() {
        when(adapter.result("bad json")).thenThrow(new IllegalArgumentException("missing ConversationID"));
        processor.process("bad json");
        verify(callbacks, org.mockito.Mockito.never()).receiveByCorrelation(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void malformedJsonIsAlsoDroppedWithoutReachingCallbacks() {
        when(adapter.result("not json")).thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "invalid callback body"));
        processor.process("not json");
        verify(callbacks, org.mockito.Mockito.never()).receiveByCorrelation(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void anUnresolvedCorrelationIsLoggedAndNotRethrown() {
        ProviderCallbackResult result = mock(ProviderCallbackResult.class);
        when(adapter.result("body")).thenReturn(result);
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no payout attempt found yet"))
                .when(callbacks).receiveByCorrelation("body", result);
        processor.process("body");
    }

    @Test
    void aGenuineStorageConflictIsLoggedAndNotRethrown() {
        ProviderCallbackResult result = mock(ProviderCallbackResult.class);
        when(adapter.result("body")).thenReturn(result);
        doThrow(new DataIntegrityViolationException("conflict")).when(callbacks).receiveByCorrelation("body", result);
        processor.process("body");
    }
}
