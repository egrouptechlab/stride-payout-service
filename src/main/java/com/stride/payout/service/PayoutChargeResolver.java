package com.stride.payout.service;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.model.MerchantServiceCharge;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanTierRepository;
import com.stride.payout.repository.MerchantServiceChargeRepository;
import com.stride.payout.util.ChargeCalculator;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Comparator;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Selects currently effective merchant fee overrides and the required tier plans for a payout.
 * Overlapping overrides resolve by latest start date, then ID. Persistence stores the calculated
 * lines as the fee snapshot used for this disbursement.
 */
@Service
@RequiredArgsConstructor
public class PayoutChargeResolver {
    private final ChargeTypeRepository chargeTypes;
    private final MerchantServiceChargeRepository serviceCharges;
    private final FeePlanTierRepository tiers;
    private final Clock clock;

    /**
     * Resolves the system charges of a merchant service. {@code PROVIDER} charge types are never
     * included: the provider's fee is priced from its tariff by {@link ProviderTariffResolver}.
     */
    public ChargeCalculationResult resolve(Long merchantServiceId, BigDecimal amount) {
        return resolve(merchantServiceId, amount, Set.of(ChargeCategory.PROVIDER));
    }

    /**
     * Resolves charges as {@link #resolve(Long, BigDecimal)} does, except that any charge type
     * whose {@code category} is in {@code excludedCategories} is never considered, mandatory or
     * not. Used to price a refund on the provider's real cost without its platform margin.
     */
    public ChargeCalculationResult resolve(Long merchantServiceId, BigDecimal amount,
            Set<ChargeCategory> excludedCategories) {
        List<ChargeType> activeTypes = chargeTypes.findByStatus(ACTIVE_STATUS).stream()
                .filter(type -> !excludedCategories.contains(type.getCategory()))
                .toList();
        List<MerchantServiceCharge> currentOverrides = selectCurrentOverrides(merchantServiceId);
        List<Long> feePlanIds = resolveFeePlanIds(activeTypes, currentOverrides);
        Map<Long, List<FeePlanTier>> tiersByPlan = tiers.findByFeePlanIdIn(feePlanIds)
                .stream().collect(Collectors.groupingBy(FeePlanTier::getFeePlanId));
        return ChargeCalculator.calculate(amount, activeTypes, currentOverrides, tiersByPlan);
    }

    private List<MerchantServiceCharge> selectCurrentOverrides(Long merchantServiceId) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), clock.getZone());
        return serviceCharges.findCurrentlyEffective(merchantServiceId, now)
                .stream()
                .collect(Collectors.toMap(MerchantServiceCharge::getChargeTypeId, charge -> charge,
                        (first, second) -> Comparator.comparing(MerchantServiceCharge::getEffectiveFrom)
                                .thenComparing(MerchantServiceCharge::getId).compare(first, second) >= 0
                                        ? first
                                        : second))
                .values().stream().toList();
    }

    private List<Long> resolveFeePlanIds(List<ChargeType> activeTypes, List<MerchantServiceCharge> currentOverrides) {
        Map<Long, Long> planByType = currentOverrides.stream().collect(Collectors.toMap(
                MerchantServiceCharge::getChargeTypeId, MerchantServiceCharge::getFeePlanId));
        List<Long> feePlanIds = activeTypes.stream()
                .filter(type -> type.isMandatory() || planByType.containsKey(type.getId()))
                .map(type -> planByType.getOrDefault(type.getId(), type.getDefaultFeePlanId()))
                .distinct()
                .toList();
        if (feePlanIds.stream().anyMatch(id -> id == null)) {
            throw new IllegalStateException("active mandatory payout charge has no fee plan");
        }
        return feePlanIds;
    }
}
