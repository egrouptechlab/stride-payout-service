package com.stride.payout.service;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.FeeType;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanTierRepository;
import com.stride.payout.repository.MerchantServiceChargeRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PayoutChargeResolverTest {
    private final ChargeTypeRepository chargeTypes = mock(ChargeTypeRepository.class);
    private final MerchantServiceChargeRepository serviceCharges = mock(MerchantServiceChargeRepository.class);
    private final FeePlanTierRepository tiers = mock(FeePlanTierRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC);

    private final PayoutChargeResolver resolver = new PayoutChargeResolver(chargeTypes, serviceCharges, tiers, clock);

    private ChargeType chargeType(long id, ChargeCategory category, long feePlanId) {
        ChargeType type = new ChargeType();
        type.setId(id);
        type.setCode(category.name());
        type.setCategory(category);
        type.setLedgerAccountCode("LEDGER_" + category);
        type.setCalculationBase(CalculationBase.AMOUNT);
        type.setMandatory(true);
        type.setDefaultFeePlanId(feePlanId);
        type.setDefaultPaidBy(PaidBy.MERCHANT);
        type.setSortOrder((short) id);
        type.setStatus(ACTIVE_STATUS);
        return type;
    }

    private FeePlanTier flatTier(long feePlanId, BigDecimal fixedFee) {
        FeePlanTier tier = new FeePlanTier();
        tier.setFeePlanId(feePlanId);
        tier.setFeeType(FeeType.FLAT_BANDS);
        tier.setMinAmount(BigDecimal.ONE);
        tier.setMaxAmount(null);
        tier.setFixedFee(fixedFee);
        tier.setFeePercent(BigDecimal.ZERO);
        tier.setMinFee(BigDecimal.ZERO);
        tier.setMaxFee(null);
        return tier;
    }

    @Test
    void resolveWithNoExclusionAppliesEveryMandatoryChargeType() {
        ChargeType margin = chargeType(1L, ChargeCategory.REVENUE, 10L);
        ChargeType providerCost = chargeType(2L, ChargeCategory.PASS_THROUGH, 20L);
        when(chargeTypes.findByStatus(ACTIVE_STATUS)).thenReturn(List.of(margin, providerCost));
        when(serviceCharges.findCurrentlyEffective(5L, clock.instant().atZone(clock.getZone()).toLocalDateTime()))
                .thenReturn(List.of());
        when(tiers.findByFeePlanIdIn(anyList())).thenReturn(
                List.of(flatTier(10L, new BigDecimal("15.00")), flatTier(20L, new BigDecimal("8.00"))));

        ChargeCalculationResult result = resolver.resolve(5L, new BigDecimal("100.00"));

        assertThat(result.getMerchantCharges()).isEqualByComparingTo(new BigDecimal("23.00"));
    }

    @Test
    void resolveExcludingRevenueSkipsThePlatformMarginChargeType() {
        ChargeType margin = chargeType(1L, ChargeCategory.REVENUE, 10L);
        ChargeType providerCost = chargeType(2L, ChargeCategory.PASS_THROUGH, 20L);
        when(chargeTypes.findByStatus(ACTIVE_STATUS)).thenReturn(List.of(margin, providerCost));
        when(serviceCharges.findCurrentlyEffective(5L, clock.instant().atZone(clock.getZone()).toLocalDateTime()))
                .thenReturn(List.of());
        when(tiers.findByFeePlanIdIn(anyList())).thenReturn(List.of(flatTier(20L, new BigDecimal("8.00"))));

        ChargeCalculationResult result = resolver.resolve(5L, new BigDecimal("100.00"), Set.of(ChargeCategory.REVENUE));

        assertThat(result.getMerchantCharges()).isEqualByComparingTo(new BigDecimal("8.00"));
    }

    @Test
    void aProviderChargeTypeIsNeverResolvedAsASystemCharge() {
        ChargeType margin = chargeType(1L, ChargeCategory.REVENUE, 10L);
        ChargeType providerFee = chargeType(2L, ChargeCategory.PROVIDER, 20L);
        when(chargeTypes.findByStatus(ACTIVE_STATUS)).thenReturn(List.of(margin, providerFee));
        when(serviceCharges.findCurrentlyEffective(5L, clock.instant().atZone(clock.getZone()).toLocalDateTime()))
                .thenReturn(List.of());
        when(tiers.findByFeePlanIdIn(anyList())).thenReturn(
                List.of(flatTier(10L, new BigDecimal("15.00")), flatTier(20L, new BigDecimal("8.00"))));

        ChargeCalculationResult result = resolver.resolve(5L, new BigDecimal("100.00"));

        assertThat(result.getMerchantCharges()).isEqualByComparingTo(new BigDecimal("15.00"));
        assertThat(result.getResolvedCharges()).extracting(ResolvedCharge::getChargeTypeId).containsExactly(1L);
    }
}
