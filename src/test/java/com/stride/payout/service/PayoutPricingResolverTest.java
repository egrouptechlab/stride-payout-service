package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.provider.spi.PayoutProvider;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutRoute;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class PayoutPricingResolverTest {
    private final PayoutChargeResolver charges = mock(PayoutChargeResolver.class);
    private final ProviderTariffResolver tariffs = mock(ProviderTariffResolver.class);
    private final PayoutProvider provider = mock(PayoutProvider.class);
    private final PayoutProviderRegistry providers = providerRegistry();

    private final PayoutPricingResolver resolver = new PayoutPricingResolver(charges, tariffs, providers);

    private final PayoutRoute route = new PayoutRoute("600000", "SAF_KE", "B2C_SHORTCODE");

    private PayoutProviderRegistry providerRegistry() {
        when(provider.providerCode()).thenReturn("SAF_KE");
        return new PayoutProviderRegistry(List.of(provider));
    }

    private PayoutRequestedEvent event(BigDecimal amount) {
        var event = new PayoutRequestedEvent();
        event.setMerchantServiceId(2L);
        event.setAmount(amount);
        event.setApplySystemCharges(true);
        event.setApplyProviderCharges(false);
        event.setPayoutId(UUID.randomUUID());
        return event;
    }

    private ResolvedCharge providerLine() {
        return ResolvedCharge.builder().chargeTypeId(30L).feePlanId(40L).baseAmount(new BigDecimal("100.00"))
                .amount(new BigDecimal("15.00")).paidBy(PaidBy.MERCHANT).ledgerAccountCode("PROVIDER_FEE").build();
    }

    @Nested
    @DisplayName("A new request is priced only when applySystemCharges is true, whatever its type")
    class SystemCharges {
        @Test
        void systemChargesOffPricesNoChargeTypesWithoutConsultingTheFeeResolver() {
            PayoutRequestedEvent event = event(new BigDecimal("100.00"));
            event.setApplySystemCharges(false);

            ChargeCalculationResult result = resolver.priceNewRequest(event, route);

            assertThat(result.getCustomerCharges()).isEqualByComparingTo("0");
            assertThat(result.getMerchantCharges()).isEqualByComparingTo("0");
            verifyNoInteractions(charges);
        }

        @Test
        void systemChargesOnResolvesTheFeePlan() {
            PayoutRequestedEvent event = event(new BigDecimal("100.00"));
            when(charges.resolve(2L, new BigDecimal("100.00"))).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(new BigDecimal("5.00")).merchantCharges(new BigDecimal("2.00"))
                    .resolvedCharges(List.of()).build());

            ChargeCalculationResult result = resolver.priceNewRequest(event, route);

            assertThat(result.getCustomerCharges()).isEqualByComparingTo("5.00");
            assertThat(result.getMerchantCharges()).isEqualByComparingTo("2.00");
        }
    }

    @Nested
    @DisplayName("The provider's tariff line is added when applyProviderCharges is true, independently of system charges")
    class ProviderCharges {
        @Test
        void providerChargesOffNeverConsultsTheTariff() {
            PayoutRequestedEvent event = event(new BigDecimal("100.00"));
            when(charges.resolve(2L, new BigDecimal("100.00"))).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(BigDecimal.ZERO).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());

            resolver.priceNewRequest(event, route);

            verifyNoInteractions(tariffs);
        }

        @Test
        void providerChargesOnAddsTheLineAndRaisesTheMerchantTotal() {
            PayoutRequestedEvent event = event(new BigDecimal("100.00"));
            event.setApplySystemCharges(false);
            event.setApplyProviderCharges(true);
            event.setType(PayoutType.PAYOUT);
            when(tariffs.resolve("SAF_KE", PayoutType.PAYOUT, new BigDecimal("100.00")))
                    .thenReturn(Optional.of(providerLine()));

            ChargeCalculationResult result = resolver.priceNewRequest(event, route);

            assertThat(result.getMerchantCharges()).isEqualByComparingTo("15.00");
            assertThat(result.getResolvedCharges()).containsExactly(providerLine());
        }

        @Test
        void aMissingTypeIsLookedUpAsAPayout() {
            PayoutRequestedEvent event = event(new BigDecimal("100.00"));
            event.setApplySystemCharges(false);
            event.setApplyProviderCharges(true);
            event.setType(null);
            when(tariffs.resolve("SAF_KE", PayoutType.PAYOUT, new BigDecimal("100.00")))
                    .thenReturn(Optional.of(providerLine()));

            resolver.priceNewRequest(event, route);

            assertThat(event.getType()).isNull();
        }
    }

    @Nested
    @DisplayName("Customer charges must leave the recipient something to be paid")
    class RecipientAmount {
        @Test
        void customerChargesEqualToTheAmountAreRejected() {
            PayoutRequestedEvent event = event(new BigDecimal("10.00"));
            when(charges.resolve(2L, new BigDecimal("10.00"))).thenReturn(ChargeCalculationResult.builder()
                    .customerCharges(new BigDecimal("10.00")).merchantCharges(BigDecimal.ZERO)
                    .resolvedCharges(List.of()).build());

            assertThatThrownBy(() -> resolver.priceNewRequest(event, route))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("customer charges must be less than the payout amount");
        }
    }
}
