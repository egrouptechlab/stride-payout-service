package com.stride.payout.controller.callback.safke;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.safke.callback.DarajaB2cCallbackAdapter;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DarajaB2cCallbackProcessorTest {
    private final DarajaB2cCallbackAdapter adapter = mock(DarajaB2cCallbackAdapter.class);

    private final PayoutCallbackService callbacks = mock(PayoutCallbackService.class);

    private final DarajaB2cCallbackProcessor processor = new DarajaB2cCallbackProcessor(adapter, callbacks);

    @Nested
    @DisplayName("A result the adapter can parse is handed to the callback service by its correlation ID")
    class ParsedResults {
        @Test
        void appliesASuccessfullyParsedResult() {
            ProviderCallbackResult result = mock(ProviderCallbackResult.class);
            when(adapter.result("body")).thenReturn(result);
            processor.process("body");
            verify(callbacks).receiveByCorrelation("body", result);
        }
    }

    @Nested
    @DisplayName("A body the adapter cannot parse, whether invalid or malformed JSON, is dropped and never reaches the callback service")
    class UnparseableBodies {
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
    }

    @Nested
    @DisplayName("A failure while applying the result, such as an unknown correlation or a storage conflict, is logged and never rethrown, since Safaricom was already acknowledged")
    class ProcessingFailures {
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
}
