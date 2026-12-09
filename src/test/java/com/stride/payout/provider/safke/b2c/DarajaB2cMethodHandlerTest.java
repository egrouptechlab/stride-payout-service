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

    @Test
    void preparesATillPaymentAsABusinessDestination() {
        PayoutMethodRequest request = requestBuilder().method("mpesa_till").recipientIdentifier(" 5123456 ")
                .type(PayoutType.PLATFORM_PAYMENT).build();

        PayoutDestination destination = handler.prepareReplayDestination(request);

        assertThat(destination.getDestinationType()).isEqualTo("TILL");
        assertThat(destination.getRecipientIdentifier()).isEqualTo("5123456");
        assertThat(destination.getDeliveryMethod()).isEqualTo("B2B");
        assertThat(destination.getDestinationReference()).isNull();
    }

    @Test
    void preparesAPaybillPaymentWithTheAccountItPaysInto() {
        PayoutMethodRequest request = requestBuilder().method("MPESA_PAYBILL").recipientIdentifier("888880")
                .accountReference(" ACC-001 ").type(PayoutType.PLATFORM_PAYMENT).build();

        PayoutDestination destination = handler.prepareReplayDestination(request);

        assertThat(destination.getDestinationType()).isEqualTo("PAYBILL");
        assertThat(destination.getRecipientIdentifier()).isEqualTo("888880");
        assertThat(destination.getDestinationReference()).isEqualTo("ACC-001");
    }

    @Test
    void refusesAPaybillPaymentWithNoAccountOrOneLongerThanDarajaAllows() {
        PayoutMethodRequest missing = requestBuilder().method("mpesa_paybill").recipientIdentifier("888880")
                .type(PayoutType.PLATFORM_PAYMENT).build();
        PayoutMethodRequest tooLong = requestBuilder().method("mpesa_paybill").recipientIdentifier("888880")
                .accountReference("12345678901234").type(PayoutType.PLATFORM_PAYMENT).build();

        assertThatThrownBy(() -> handler.prepareReplayDestination(missing))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> handler.prepareReplayDestination(tooLong))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesATillNumberThatIsNotDigits() {
        PayoutMethodRequest request = requestBuilder().method("mpesa_till").recipientIdentifier("51-23456")
                .type(PayoutType.PLATFORM_PAYMENT).build();

        assertThatThrownBy(() -> handler.prepareReplayDestination(request))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void offersTillAndPaybillAlongsideMpesa() {
        assertThat(handler.supportedMethods()).contains("mpesa", "mpesa_till", "mpesa_paybill");
    }
}
