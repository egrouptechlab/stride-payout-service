package com.stride.payout.provider.safke.b2c;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.provider.spi.PayoutMethodRequest;
import com.stride.payout.provider.spi.PayoutRoute;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DarajaB2cMethodHandlerTest {
    private final DarajaB2cMethodHandler handler = new DarajaB2cMethodHandler();

    private final PayoutRoute route = new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE");

    private PayoutMethodRequest request(String recipient, String currency) {
        return PayoutMethodRequest.builder().recipientIdentifier(recipient)
                .amount(new BigDecimal("100.00")).currency(currency).build();
    }

    @Nested
    @DisplayName("A Kenyan mobile number becomes an M-Pesa mobile-money destination in international format")
    class Destination {
        @Test
        void preparesKenyanMobileMoneyDestination() {
            var destination = handler.prepare(request("0712345678", "KES"), route);

            assertThat(destination.getRecipientIdentifier()).isEqualTo("+254712345678");
            assertThat(destination.getDestinationType()).isEqualTo("MOBILE_MONEY");
            assertThat(destination.getDeliveryMethod()).isEqualTo("MOBILE_MONEY");
            assertThat(destination.getPurpose()).isEqualTo("BUSINESS");
        }
    }

    @Nested
    @DisplayName("An unsupported source account, a non-KES currency or a fractional amount is refused before anything is saved")
    class Refusals {
        @Test
        void rejectsUnsupportedSourceAndCurrencyBeforePersistence() {
            assertThatThrownBy(() -> handler.prepare(request("0712345678", "KES"),
                    new PayoutRoute("123", "SAF_KE", "BANK_ACCOUNT")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("account");
            assertThatThrownBy(() -> handler.prepare(request("0712345678", "USD"), route))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("KES");
            assertThatThrownBy(() -> handler.prepare(
                    PayoutMethodRequest.builder().recipientIdentifier("0712345678")
                            .amount(new BigDecimal("100.01")).currency("KES").build(), route))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("whole-unit");
        }
    }
}
