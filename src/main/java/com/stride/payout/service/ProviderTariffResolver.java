package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.model.MerchantServiceCharge;
import com.stride.payout.model.ProviderTariff;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanTierRepository;
import com.stride.payout.repository.ProviderTariffRepository;
import com.stride.payout.util.ChargeCalculator;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Prices what a payment provider charges for a send, from the tariff in effect now for that
 * provider and send type. The fee plan's tiers are applied by {@link ChargeCalculator}, so a
 * tariff behaves like every other fee plan. The line is the merchant's cost.
 */
@Service
@RequiredArgsConstructor
public class ProviderTariffResolver {
    private final ProviderTariffRepository tariffs;
    private final ChargeTypeRepository chargeTypes;
    private final FeePlanTierRepository tiers;
    private final Clock clock;

    /**
     * @return the provider's fee line, or empty when no tariff is in effect for the provider and type
     * @throws IllegalStateException if more than one tariff is in effect, or the tariff's charge
     *                               type or fee plan tiers are missing
     */
    public Optional<ResolvedCharge> resolve(String providerCode, PayoutType type, BigDecimal amount) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), clock.getZone());
        List<ProviderTariff> inEffect = tariffs.findEffective(providerCode, type, now);
        if (inEffect.isEmpty()) return Optional.empty();
        if (inEffect.size() > 1) {
            throw new IllegalStateException("more than one provider tariff is in effect: providerCode="
                    + providerCode + ", type=" + type);
        }
        ProviderTariff tariff = inEffect.get(0);
        ChargeType chargeType = chargeTypes.findById(tariff.getChargeTypeId())
                .orElseThrow(() -> new IllegalStateException("provider tariff " + tariff.getId() + " has no charge type"));
        Map<Long, List<FeePlanTier>> tiersByPlan = tiers.findByFeePlanIdIn(List.of(tariff.getFeePlanId()))
                .stream().collect(Collectors.groupingBy(FeePlanTier::getFeePlanId));
        ChargeCalculationResult priced = ChargeCalculator.calculate(amount, List.of(chargeType),
                List.of(assignment(tariff)), tiersByPlan);
        return Optional.of(priced.getResolvedCharges().get(0));
    }

    /** The tariff stands in for a merchant override: it names the plan and fixes the merchant as payer. */
    private MerchantServiceCharge assignment(ProviderTariff tariff) {
        MerchantServiceCharge assignment = new MerchantServiceCharge();
        assignment.setChargeTypeId(tariff.getChargeTypeId());
        assignment.setFeePlanId(tariff.getFeePlanId());
        assignment.setPaidBy(PaidBy.MERCHANT);
        return assignment;
    }
}
