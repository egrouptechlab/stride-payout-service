package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.FeeType;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.model.MerchantServiceCharge;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanTierRepository;
import com.stride.payout.repository.MerchantServiceChargeRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class PayoutChargeResolverTest {
    private final ChargeTypeRepository chargeTypes = mock(ChargeTypeRepository.class);

    private final MerchantServiceChargeRepository serviceCharges = mock(MerchantServiceChargeRepository.class);

    private final FeePlanTierRepository tiers = mock(FeePlanTierRepository.class);

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-23T12:00:00Z"), ZoneOffset.UTC);

    @Nested
    @DisplayName("Charges come from the service's fee plan, and the newest effective override wins whatever order the repository returns")
    class Pricing {
        @Test
        void resolvesCurrentPayoutChargeUsingTheServiceFeePlan() {
            ChargeType chargeType = new ChargeType();
            chargeType.setId(4L);
            chargeType.setCategory(ChargeCategory.REVENUE);
            chargeType.setCalculationBase(CalculationBase.AMOUNT);
            chargeType.setMandatory(true);
            chargeType.setDefaultFeePlanId(12L);
            chargeType.setDefaultPaidBy(PaidBy.CUSTOMER);
            chargeType.setSortOrder((short) 1);
            chargeType.setStatus("ACTIVE");
            when(chargeTypes.findByStatus("ACTIVE")).thenReturn(List.of(chargeType));
            when(serviceCharges.findCurrentlyEffective(7L, LocalDateTime.of(2026, 11, 23, 12, 0)))
                    .thenReturn(List.of());
            FeePlanTier tier = new FeePlanTier();
            tier.setFeePlanId(12L);
            tier.setFeeType(FeeType.FLAT_BANDS);
            tier.setMinAmount(BigDecimal.ZERO);
            tier.setFixedFee(new BigDecimal("5.00"));
            tier.setFeePercent(BigDecimal.ZERO);
            tier.setMinFee(BigDecimal.ZERO);
            when(tiers.findByFeePlanIdIn(List.of(12L))).thenReturn(List.of(tier));

            var result = new PayoutChargeResolver(chargeTypes, serviceCharges, tiers, clock)
                    .resolve(7L, new BigDecimal("100.00"));

            assertThat(result.getCustomerCharges()).isEqualByComparingTo("5.00");
            assertThat(result.getMerchantCharges()).isEqualByComparingTo("0.00");
            assertThat(result.getResolvedCharges()).hasSize(1);
        }

        @Test
        void newestEffectiveOverrideWinsRegardlessOfRepositoryOrder() {
            ChargeType type = new ChargeType();
            type.setId(4L);
            type.setCalculationBase(CalculationBase.AMOUNT);
            type.setSortOrder((short) 1);
            MerchantServiceCharge old = new MerchantServiceCharge();
            old.setId(1L);
            old.setChargeTypeId(4L);
            old.setFeePlanId(11L);
            old.setEffectiveFrom(LocalDateTime.of(2026, 1, 1, 0, 0));
            old.setPaidBy(PaidBy.MERCHANT);
            MerchantServiceCharge recent = new MerchantServiceCharge();
            recent.setId(2L);
            recent.setChargeTypeId(4L);
            recent.setFeePlanId(12L);
            recent.setEffectiveFrom(LocalDateTime.of(2026, 2, 1, 0, 0));
            recent.setPaidBy(PaidBy.CUSTOMER);
            FeePlanTier tier = new FeePlanTier();
            tier.setFeePlanId(12L);
            tier.setFeeType(FeeType.FLAT_BANDS);
            tier.setMinAmount(BigDecimal.ZERO);
            tier.setFixedFee(new BigDecimal("5"));
            when(chargeTypes.findByStatus("ACTIVE")).thenReturn(List.of(type));
            when(serviceCharges.findCurrentlyEffective(7L, LocalDateTime.of(2026, 11, 23, 12, 0)))
                    .thenReturn(List.of(recent, old)).thenReturn(List.of(old, recent));
            when(tiers.findByFeePlanIdIn(List.of(12L))).thenReturn(List.of(tier));
            var resolver = new PayoutChargeResolver(chargeTypes, serviceCharges, tiers, clock);

            assertThat(resolver.resolve(7L, new BigDecimal("100")).getCustomerCharges()).isEqualByComparingTo("5");
            assertThat(resolver.resolve(7L, new BigDecimal("100")).getCustomerCharges()).isEqualByComparingTo("5");
        }
    }

    @Nested
    @DisplayName("A missing or ambiguous fee tier refuses to price the payout")
    class Tiers {
        @Test
        void refusesMissingOrAmbiguousTiers() {
            ChargeType type = new ChargeType();
            type.setId(4L);
            type.setMandatory(true);
            type.setDefaultFeePlanId(12L);
            type.setDefaultPaidBy(PaidBy.MERCHANT);
            type.setCalculationBase(CalculationBase.AMOUNT);
            type.setSortOrder((short) 1);
            when(chargeTypes.findByStatus("ACTIVE")).thenReturn(List.of(type));
            when(serviceCharges.findCurrentlyEffective(7L, LocalDateTime.of(2026, 11, 23, 12, 0)))
                    .thenReturn(List.of());
            when(tiers.findByFeePlanIdIn(List.of(12L))).thenReturn(List.of());
            var resolver = new PayoutChargeResolver(chargeTypes, serviceCharges, tiers, clock);

            assertThatThrownBy(() -> resolver.resolve(7L, new BigDecimal("100")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("tier");

            FeePlanTier first = new FeePlanTier();
            first.setFeePlanId(12L);
            first.setMinAmount(BigDecimal.ZERO);
            first.setMaxAmount(new BigDecimal("100"));
            FeePlanTier second = new FeePlanTier();
            second.setFeePlanId(12L);
            second.setMinAmount(new BigDecimal("100"));
            when(tiers.findByFeePlanIdIn(List.of(12L))).thenReturn(List.of(first, second));
            assertThatThrownBy(() -> resolver.resolve(7L, new BigDecimal("100")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("tier");
        }
    }
}
