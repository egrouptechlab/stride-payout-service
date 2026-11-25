package com.stride.payout.util;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.FeeType;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.model.MerchantServiceCharge;
import com.stride.shared.util.MoneyUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/**
 * Resolves charge tiers from caller-supplied configuration data. Payment requests, unbound
 * payment references, and suspense allocations share this calculation while persisting results
 * in their own entity types. This utility performs no repository reads.
 */
@Slf4j
@UtilityClass
public class ChargeCalculator {

    /**
     * Applies service overrides or mandatory defaults in {@code sortOrder} so charge-on-charge
     * fees can use earlier results. An absent, non-mandatory base charge contributes zero.
     * Exactly one tier must match each applicable charge. Percentage fees round upward to whole
     * units before fee caps are applied.
     *
     * @param amount                 the payment amount already normalized to whole units
     * @param activeChargeTypes      every {@code ACTIVE} charge type, any order
     * @param currentlyEffective     the target service's currently-effective charge overrides
     * @param tiersByFeePlanId       every fee plan's rate bands, keyed by {@code feePlanId}
     * @return customer and merchant totals with charges retaining their ledger destinations
     */
    public ChargeCalculationResult calculate(BigDecimal amount, List<ChargeType> activeChargeTypes,
            List<MerchantServiceCharge> currentlyEffective, Map<Long, List<FeePlanTier>> tiersByFeePlanId) {
        CalculationContext context = new CalculationContext(amount, indexByChargeType(currentlyEffective),
                tiersByFeePlanId);
        List<ResolvedCharge> resolvedCharges = resolveCharges(activeChargeTypes, context);
        BigDecimal customerCharges = totalForPayer(resolvedCharges, PaidBy.CUSTOMER);
        BigDecimal merchantCharges = totalForPayer(resolvedCharges, PaidBy.MERCHANT);

        log.debug("[ChargeCalculator][Calculate] resolved: amount={}, chargeCount={}, customerCharges={}, "
                + "merchantCharges={}", amount, resolvedCharges.size(), customerCharges, merchantCharges);

        return ChargeCalculationResult.builder()
                .customerCharges(customerCharges)
                .merchantCharges(merchantCharges)
                .resolvedCharges(List.copyOf(resolvedCharges))
                .build();
    }

    private Map<Long, MerchantServiceCharge> indexByChargeType(List<MerchantServiceCharge> currentlyEffective) {
        Map<Long, MerchantServiceCharge> configuredByChargeTypeId = new HashMap<>();
        for (MerchantServiceCharge charge : currentlyEffective) {
            configuredByChargeTypeId.put(charge.getChargeTypeId(), charge);
        }
        return configuredByChargeTypeId;
    }

    private List<ResolvedCharge> resolveCharges(List<ChargeType> activeChargeTypes, CalculationContext context) {
        List<ChargeType> sortedChargeTypes = new ArrayList<>(activeChargeTypes);
        sortedChargeTypes.sort(Comparator.comparing(ChargeType::getSortOrder));
        List<ResolvedCharge> resolvedCharges = new ArrayList<>();

        for (ChargeType chargeType : sortedChargeTypes) {
            resolveCharge(chargeType, context)
                    .ifPresent(charge -> {
                        context.computedByChargeTypeId().put(chargeType.getId(), charge.getAmount());
                        resolvedCharges.add(charge);
                    });
        }
        return resolvedCharges;
    }

    private Optional<ResolvedCharge> resolveCharge(ChargeType chargeType, CalculationContext context) {
        MerchantServiceCharge configured = context.configuredByChargeTypeId().get(chargeType.getId());
        if (!isApplicable(chargeType, configured)) return Optional.empty();
        return Optional.of(createResolvedCharge(chargeType, configured, context));
    }

    private boolean isApplicable(ChargeType chargeType, MerchantServiceCharge configured) {
        return configured != null || chargeType.isMandatory();
    }

    private ResolvedCharge createResolvedCharge(ChargeType chargeType, MerchantServiceCharge configured,
            CalculationContext context) {
        Long feePlanId = configured == null ? chargeType.getDefaultFeePlanId() : configured.getFeePlanId();
        PaidBy paidBy = configured == null ? chargeType.getDefaultPaidBy() : configured.getPaidBy();
        BigDecimal base = calculationBase(chargeType, context.amount(), context.computedByChargeTypeId());
        List<FeePlanTier> tiers = context.tiersByFeePlanId().getOrDefault(feePlanId, List.of());
        BigDecimal chargeAmount = resolveTierAmount(chargeType.getId(), tiers, base);
        return ResolvedCharge.builder()
                .chargeTypeId(chargeType.getId())
                .merchantServiceChargeId(configured == null ? null : configured.getId())
                .feePlanId(feePlanId)
                .baseAmount(base)
                .amount(chargeAmount)
                .paidBy(paidBy)
                .payeeRef(configured == null ? null : configured.getPayeeRef())
                .ledgerAccountCode(chargeType.getLedgerAccountCode())
                .build();
    }

    private BigDecimal calculationBase(ChargeType chargeType, BigDecimal amount,
            Map<Long, BigDecimal> computedByChargeTypeId) {
        return chargeType.getCalculationBase() == CalculationBase.CHARGE
                ? computedByChargeTypeId.getOrDefault(chargeType.getBaseChargeTypeId(), BigDecimal.ZERO)
                : amount;
    }

    private BigDecimal totalForPayer(List<ResolvedCharge> charges, PaidBy payer) {
        return charges.stream()
                .filter(charge -> charge.getPaidBy() == payer)
                .map(ResolvedCharge::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Optional<FeePlanTier> matchingTier(List<FeePlanTier> tiers, BigDecimal base) {
        FeePlanTier match = null;
        for (FeePlanTier candidate : tiers) {
            boolean aboveMin = candidate.getMinAmount().compareTo(base) <= 0;
            boolean belowMax = candidate.getMaxAmount() == null || candidate.getMaxAmount().compareTo(base) >= 0;
            if (aboveMin && belowMax) {
                if (match != null) {
                    throw new IllegalStateException("multiple fee tiers match the charge base");
                }
                match = candidate;
            }
        }
        return Optional.ofNullable(match);
    }

    private BigDecimal resolveTierAmount(Long chargeTypeId, List<FeePlanTier> tiers, BigDecimal base) {
        Optional<FeePlanTier> match = matchingTier(tiers, base);
        if (match.isEmpty()) {
            throw new IllegalStateException("no fee tier matches charge type " + chargeTypeId);
        }
        FeePlanTier tier = match.get();
        if (tier.getFeeType() == FeeType.FLAT_BANDS) {
            return MoneyUtils.roundUpToTwoDecimals(tier.getFixedFee());
        }
        return percentageFee(tier, base);
    }

    private BigDecimal percentageFee(FeePlanTier tier, BigDecimal base) {
        // Money is whole units everywhere; round to the unit first (CEILING, never to nearest).
        BigDecimal computed = base.multiply(tier.getFeePercent())
                .divide(new BigDecimal("100"), 0, RoundingMode.CEILING);
        if (computed.compareTo(tier.getMinFee()) < 0) {
            computed = tier.getMinFee();
        }
        if (tier.getMaxFee() != null && computed.compareTo(tier.getMaxFee()) > 0) {
            computed = tier.getMaxFee();
        }
        // Restate at scale 2 regardless of which branch won, to match the decimal(15,2) column.
        return MoneyUtils.roundUpToTwoDecimals(computed);
    }

    private record CalculationContext(
            BigDecimal amount,
            Map<Long, MerchantServiceCharge> configuredByChargeTypeId,
            Map<Long, List<FeePlanTier>> tiersByFeePlanId,
            Map<Long, BigDecimal> computedByChargeTypeId) {
        private CalculationContext(BigDecimal amount,
                Map<Long, MerchantServiceCharge> configuredByChargeTypeId,
                Map<Long, List<FeePlanTier>> tiersByFeePlanId) {
            this(amount, configuredByChargeTypeId, tiersByFeePlanId, new HashMap<>());
        }
    }
}
