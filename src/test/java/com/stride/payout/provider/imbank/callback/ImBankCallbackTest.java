package com.stride.payout.provider.imbank.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.ProviderCallbackOutcome;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.service.callback.PayoutCallbackService;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ImBankCallbackTest {
    private static final String SECRET = "0123456789012345678901234567890123456789";

    private final ImBankCallbackAdapter adapter = new ImBankCallbackAdapter(new ObjectMapper());

    private final PayoutCallbackService callbacks = mock(PayoutCallbackService.class);

    private ImBankCallbackController controller() {
        return controller(SECRET);
    }

    private ImBankCallbackController controller(String configuredSecret) {
        var accounts = mock(PayoutAccountRepository.class);
        var account = new PayoutAccount();
        account.setIdentifier("0123456789");
        when(accounts.findById(3L)).thenReturn(Optional.of(account));
        var settings = new ImBankAccountSettings();
        settings.setAccountNumber("0123456789");
        settings.setCallbackSecret(configuredSecret);
        var config = new ImBankConfig();
        config.setAccounts(Map.of("main", settings));
        return new ImBankCallbackController(config, accounts, adapter, callbacks);
    }

    private String body(String status, String transactionId) {
        return "{\"bankReferenceId\":\"900000000005\",\"bankStatus\":\"" + status
                + "\",\"additions\":{\"transactionID\":\"" + transactionId + "\",\"beneficiaryName\":\"JANE DOE\"}}";
    }

    @Nested
    @DisplayName("I&M callback statuses map to a payout outcome with its reference, transaction ID and beneficiary name")
    class StatusMapping {
        @Test
        void mapsStatuses() {
            var success = adapter.normalizeResult(body("processed", "FT1"));
            assertThat(success.getOutcome()).isEqualTo(ProviderCallbackOutcome.SUCCESS);
            assertThat(success.getProviderCorrelationId()).isEqualTo("900000000005");
            assertThat(success.getProviderTransactionId()).isEqualTo("IM-FT1");
            assertThat(success.getBeneficiaryName()).isEqualTo("JANE DOE");
            assertThat(success.isAmountReported()).isFalse();
            assertThat(adapter.normalizeResult(body("FAILED", "FT1")).getOutcome()).isEqualTo(ProviderCallbackOutcome.FAILURE);
            assertThat(adapter.normalizeResult(body("PENDING", "FT1")).getOutcome()).isEqualTo(ProviderCallbackOutcome.UNKNOWN);
            assertThat(adapter.normalizeResult(body("PROCESSED", "")).getOutcome()).isEqualTo(ProviderCallbackOutcome.UNKNOWN);
            for (String malformed : new String[] {"", "not-json", "[1]", "{\"bankStatus\":\"PROCESSED\"}"}) {
                ProviderCallbackResult result = adapter.normalizeResult(malformed);
                assertThat(result.getOutcome()).isEqualTo(ProviderCallbackOutcome.UNKNOWN);
                assertThat(result.getProviderCorrelationId()).isNull();
            }
        }
    }

    @Nested
    @DisplayName("A callback with the wrong secret or account, or to an account whose configured secret is too short, is answered 404 and nothing is stored")
    class CallbackAuthentication {
        @Test
        void wrongSecretOrAccountIsNotFoundAndStoresNothing() {
            assertThat(controller().receive(3L, "wrong", body("FAILED", "x")).getStatusCode().value()).isEqualTo(404);
            assertThat(controller().receive(4L, SECRET, body("FAILED", "x")).getStatusCode().value()).isEqualTo(404);
            verifyNoInteractions(callbacks);
        }

        @Test
        void aShortSecretIsNeverAccepted() {
            assertThat(controller("short").receive(3L, "short", body("FAILED", "x")).getStatusCode().value())
                    .isEqualTo(404);
            verifyNoInteractions(callbacks);
        }
    }

    @Nested
    @DisplayName("An authenticated callback is stored and acknowledged with 200 even when its body is malformed; a storage failure answers 500 so I&M redelivers")
    class Storage {
        @Test
        void storesAndAcknowledgesEvenMalformedBodies() {
            var response = controller().receive(3L, SECRET, null);
            assertThat(response.getStatusCode().value()).isEqualTo(200);
            assertThat(response.getBody()).isEqualTo(Map.of("status", "OK", "message", "Callback received"));
            verify(callbacks).receive(any(), any(), any());
        }

        @Test
        void storageFailureAsksForRedelivery() {
            doThrow(new IllegalStateException("db down")).when(callbacks).receive(any(), any(), any());
            assertThat(controller().receive(3L, SECRET, body("FAILED", "x")).getStatusCode().value()).isEqualTo(500);
        }
    }
}
