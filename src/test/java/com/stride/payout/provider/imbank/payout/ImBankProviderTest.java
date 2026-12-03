package com.stride.payout.provider.imbank.payout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.provider.imbank.config.ImBankAccountSettings;
import com.stride.payout.provider.imbank.config.ImBankConfig;
import com.stride.payout.provider.spi.AcceptedPayout;
import com.stride.payout.provider.spi.PayoutProviderRequest;
import com.stride.payout.provider.spi.PreDispatchException;
import com.stride.payout.provider.spi.ProviderDispatchResult;
import com.stride.payout.provider.spi.RejectedPayout;
import com.stride.payout.provider.spi.SettledPayout;
import com.stride.payout.provider.spi.UncertainPayout;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ImBankProviderTest {
    private final ImBankConfig config = config();

    private final ImBankGateway gateway = mock(ImBankGateway.class);

    private final ImBankProvider provider = new ImBankProvider(config, new ImBankPaymentFactory(), gateway);

    private ProviderDispatchResult dispatch(int status, String code, String transactionId) {
        when(gateway.pay(any(), eq("900000000005"), any()))
                .thenReturn(new ImBankReply(status, code, "message", transactionId));
        return provider.dispatch(request());
    }

    private static ImBankConfig config() {
        var config = new ImBankConfig();
        var account = new ImBankAccountSettings();
        account.setAccountNumber("0123456789");
        account.setSenderName("Stride");
        config.setAccounts(Map.of("main", account));
        config.setEnabled(true);
        return config;
    }

    private PayoutProviderRequest request() {
        var request = new PayoutProviderRequest();
        request.setPayoutId(5L);
        request.setOriginReference("origin");
        request.setSourceIdentifier("0123456789");
        request.setRecipientIdentifier("+254712345678");
        request.setAmount(new BigDecimal("100.00"));
        request.setCurrency("KES");
        request.setPurpose("BUSINESS");
        request.setReference("INV-1");
        request.setDestinationType("MOBILE_MONEY");
        return request;
    }

    @Nested
    @DisplayName("Our I&M reference is 9 followed by the payout ID padded to 11 digits")
    class Reference {
        @Test
        void referenceIsNineFollowedByElevenDigits() {
            assertThat(provider.reference(842912L, "0123456789")).contains("900000842912");
        }
    }

    @Nested
    @DisplayName("Replies are classified: SUCCESS with a transaction settles, ACCEPTED is accepted, FAILED, 400, 401 and 403 are rejected, and anything else or a transport failure is uncertain")
    class ReplyClassification {
        @Test
        void classifiesReplies() {
            assertThat(dispatch(200, "SUCCESS", "FT1")).isEqualTo(new SettledPayout("IM-FT1"));
            assertThat(dispatch(200, "SUCCESS", null)).isInstanceOf(UncertainPayout.class);
            assertThat(dispatch(200, "ACCEPTED", null)).isEqualTo(new AcceptedPayout("900000000005"));
            assertThat(dispatch(200, "FAILED", null)).isInstanceOf(RejectedPayout.class);
            assertThat(dispatch(400, null, null)).isInstanceOf(RejectedPayout.class);
            assertThat(dispatch(401, null, null)).isInstanceOf(RejectedPayout.class);
            assertThat(dispatch(403, null, null)).isInstanceOf(RejectedPayout.class);
            assertThat(dispatch(409, null, null)).isInstanceOf(UncertainPayout.class);
            assertThat(dispatch(429, null, null)).isInstanceOf(UncertainPayout.class);
            assertThat(dispatch(200, null, null)).isInstanceOf(UncertainPayout.class);
            assertThat(dispatch(200, "PENDING", null)).isInstanceOf(UncertainPayout.class);
            assertThat(dispatch(500, "FAILED", null)).isInstanceOf(UncertainPayout.class);
        }

        @Test
        void transportFailureIsUncertain() {
            when(gateway.pay(any(), eq("900000000005"), any())).thenThrow(new ImBankTransportException(null));
            assertThat(provider.dispatch(request())).isInstanceOf(UncertainPayout.class);
        }
    }

    @Nested
    @DisplayName("A disabled provider or a fractional recipient amount is refused before the gateway is called")
    class NothingSent {
        @Test
        void disabledProviderSendsNothing() {
            config.setEnabled(false);
            assertThat(provider.sendingDisabled()).isTrue();
            assertThatThrownBy(() -> provider.dispatch(request())).isInstanceOf(PreDispatchException.class);
            verifyNoInteractions(gateway);
        }

        @Test
        void fractionalRecipientAmountIsRejectedBeforeSending() {
            var request = request();
            request.setAmount(new BigDecimal("89.50"));
            assertThatThrownBy(() -> provider.dispatch(request)).isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(gateway);
        }
    }
}
