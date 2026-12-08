package com.stride.payout.service;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.FeeType;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.model.ProviderTariff;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanTierRepository;
import com.stride.payout.repository.ProviderTariffRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ProviderTariffResolverTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 0, 0);

    private final ProviderTariffRepository tariffs = mock(ProviderTariffRepository.class);
    private final ChargeTypeRepository chargeTypes = mock(ChargeTypeRepository.class);
    private final FeePlanTierRepository tiers = mock(FeePlanTierRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC);

    private final ProviderTariffResolver resolver = new ProviderTariffResolver(tariffs, chargeTypes, tiers, clock);

    private ProviderTariff tariff(long id, long chargeTypeId, long feePlanId) {
        ProviderTariff tariff = new ProviderTariff();
        tariff.setId(id);
        tariff.setPayoutType(PayoutType.REFUND);
        tariff.setChargeTypeId(chargeTypeId);
        tariff.setFeePlanId(feePlanId);
        return tariff;
    }

    private ChargeType providerChargeType(long id) {
        ChargeType type = new ChargeType();
        type.setId(id);
        type.setCode("SAF_KE_PROVIDER_FEE");
        type.setCategory(ChargeCategory.PROVIDER);
        type.setLedgerAccountCode("PROVIDER_FEE");
        type.setCalculationBase(CalculationBase.AMOUNT);
        type.setMandatory(false);
        type.setDefaultPaidBy(PaidBy.MERCHANT);
        type.setSortOrder((short) 90);
        type.setStatus(ACTIVE_STATUS);
        return type;
    }

    private FeePlanTier band(long feePlanId, String min, String max, String fee) {
        FeePlanTier tier = new FeePlanTier();
        tier.setFeePlanId(feePlanId);
        tier.setFeeType(FeeType.FLAT_BANDS);
        tier.setMinAmount(new BigDecimal(min));
        tier.setMaxAmount(max == null ? null : new BigDecimal(max));
        tier.setFixedFee(new BigDecimal(fee));
        tier.setFeePercent(BigDecimal.ZERO);
        tier.setMinFee(BigDecimal.ZERO);
        tier.setMaxFee(null);
        return tier;
    }

    private void givenTariffWithBands(ProviderTariff tariff, FeePlanTier... bands) {
        when(tariffs.findEffective("SAF_KE", PayoutType.REFUND, NOW)).thenReturn(List.of(tariff));
        when(chargeTypes.findById(tariff.getChargeTypeId())).thenReturn(Optional.of(providerChargeType(tariff.getChargeTypeId())));
        when(tiers.findByFeePlanIdIn(anyList())).thenReturn(List.of(bands));
    }

    @Nested
    @DisplayName("The provider's tariff for a provider and send type is priced from its fee plan tiers")
    class Pricing {
        @Test
        void tariffForProviderAndTypeIsPriced() {
            givenTariffWithBands(tariff(1L, 30L, 40L),
                    band(40L, "1", "100", "10"), band(40L, "101", "500", "15"), band(40L, "501", null, "20"));

            Optional<ResolvedCharge> line = resolver.resolve("SAF_KE", PayoutType.REFUND, new BigDecimal("400"));

            assertThat(line).hasValueSatisfying(charge -> {
                assertThat(charge.getAmount()).isEqualByComparingTo("15");
                assertThat(charge.getChargeTypeId()).isEqualTo(30L);
                assertThat(charge.getFeePlanId()).isEqualTo(40L);
                assertThat(charge.getPaidBy()).isEqualTo(PaidBy.MERCHANT);
                assertThat(charge.getLedgerAccountCode()).isEqualTo("PROVIDER_FEE");
            });
        }

        @Test
        void noTariffRowMeansNoLine() {
            when(tariffs.findEffective("SAF_KE", PayoutType.REFUND, NOW)).thenReturn(List.of());

            assertThat(resolver.resolve("SAF_KE", PayoutType.REFUND, new BigDecimal("400"))).isEmpty();
        }
    }

    @Nested
    @DisplayName("Only the tariff in effect now counts; more than one in effect is a configuration error")
    class Effectiveness {
        @Test
        void tariffIsPickedByEffectiveDate() {
            ProviderTariff inEffect = tariff(2L, 30L, 41L);
            when(tariffs.findEffective("SAF_KE", PayoutType.REFUND, NOW)).thenReturn(List.of(inEffect));
            when(tariffs.findEffective("SAF_KE", PayoutType.REFUND, NOW.minusYears(1))).thenReturn(List.of());
            when(chargeTypes.findById(30L)).thenReturn(Optional.of(providerChargeType(30L)));
            when(tiers.findByFeePlanIdIn(anyList())).thenReturn(List.of(band(41L, "1", null, "25")));

            Optional<ResolvedCharge> line = resolver.resolve("SAF_KE", PayoutType.REFUND, new BigDecimal("400"));

            assertThat(line).hasValueSatisfying(charge -> assertThat(charge.getFeePlanId()).isEqualTo(41L));
        }

        @Test
        void twoRowsInEffectIsAnError() {
            when(tariffs.findEffective("SAF_KE", PayoutType.REFUND, NOW))
                    .thenReturn(List.of(tariff(1L, 30L, 40L), tariff(2L, 30L, 41L)));

            assertThatThrownBy(() -> resolver.resolve("SAF_KE", PayoutType.REFUND, new BigDecimal("400")))
                    .isInstanceOf(IllegalStateException.class);
        }
    }
}
