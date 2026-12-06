package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.provider.spi.PayoutMethodRequest;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DarajaB2cMethodHandlerTest {
    private final DarajaB2cMethodHandler handler = new DarajaB2cMethodHandler();

    private PayoutMethodRequest.PayoutMethodRequestBuilder requestBuilder() {
        return PayoutMethodRequest.builder()
                .recipientIdentifier("0712345678")
                .amount(new BigDecimal("100"))
                .currency("KES");
    }

    @Test
    void prepareReplaySetsDestinationReferenceFromAccountReferenceForAReversal() {
        PayoutMethodRequest request = requestBuilder()
                .type(PayoutType.REVERSAL).accountReference("SKE52PAWR9").build();

        PayoutDestination destination = handler.prepareReplayDestination(request);

        assertThat(destination.getDestinationReference()).isEqualTo("SKE52PAWR9");
    }

    @Test
    void prepareReplayRejectsAReversalWithBlankAccountReference() {
        PayoutMethodRequest request = requestBuilder()
                .type(PayoutType.REVERSAL).accountReference("  ").build();

        assertThatThrownBy(() -> handler.prepareReplayDestination(request))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aReversalWithNoRecipientIsSentToTheOriginalTransaction() {
        PayoutMethodRequest request = requestBuilder().recipientIdentifier(null)
                .type(PayoutType.REVERSAL).accountReference("SKE52PAWR9").build();

        PayoutDestination destination = handler.prepareReplayDestination(request);

        assertThat(destination.getDestinationType()).isEqualTo("TRANSACTION");
        assertThat(destination.getRecipientIdentifier()).isEqualTo("SKE52PAWR9");
        assertThat(destination.getDestinationReference()).isEqualTo("SKE52PAWR9");
    }

    @Test
    void anOrdinaryPayoutWithNoRecipientIsStillRefused() {
        PayoutMethodRequest request = requestBuilder().recipientIdentifier(null).type(PayoutType.PAYOUT).build();

        assertThatThrownBy(() -> handler.prepareReplayDestination(request))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void prepareReplayLeavesDestinationReferenceUnsetForAnOrdinaryPayout() {
        PayoutMethodRequest request = requestBuilder()
                .type(PayoutType.PAYOUT).accountReference("whatever").build();

        PayoutDestination destination = handler.prepareReplayDestination(request);

        assertThat(destination.getDestinationReference()).isNull();
    }
}
