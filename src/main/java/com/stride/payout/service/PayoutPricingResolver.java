package com.stride.payout.service;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.ResolvedCharge;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.provider.spi.PayoutProviderRegistry;
import com.stride.payout.provider.spi.PayoutRoute;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Prices a new (not replayed) payout request: the system charges when {@code applySystemCharges}
 * is on, plus the provider's tariff line when {@code applyProviderCharges} is on. The two flags
 * are independent. A replayed request's charges are read back from the stored payout instead, by
 * {@link PayoutDispatchService}; this resolver is never consulted for a replay.
 */
@Service
@RequiredArgsConstructor
public class PayoutPricingResolver {
    private final PayoutChargeResolver charges;
    private final ProviderTariffResolver tariffs;
    private final PayoutProviderRegistry providers;

    /**
     * Resolves and validates the charges for a request not yet saved.
     *
     * @throws IllegalArgumentException if the resolved customer charges are not less than the amount
     */
    public ChargeCalculationResult priceNewRequest(PayoutRequestedEvent event, PayoutRoute route) {
        ChargeCalculationResult chargeResult = event.isApplySystemCharges()
                ? resolveCharges(event, route)
                : zeroCharges();
        if (event.isApplyProviderCharges()) {
            chargeResult = addProviderCharge(chargeResult, event, route);
        }
        requireRecipientAmount(event, chargeResult);
        return chargeResult;
    }

    private ChargeCalculationResult addProviderCharge(ChargeCalculationResult chargeResult,
            PayoutRequestedEvent event, PayoutRoute route) {
        PayoutType type = event.getType() == null ? PayoutType.PAYOUT : event.getType();
        return tariffs.resolve(route.getProviderCode(), type, event.getAmount())
                .map(line -> withLine(chargeResult, line))
                .orElse(chargeResult);
    }

    /** The provider's fee is always the merchant's, so it only raises {@code merchantCharges}. */
    private ChargeCalculationResult withLine(ChargeCalculationResult chargeResult, ResolvedCharge line) {
        List<ResolvedCharge> lines = new ArrayList<>(chargeResult.getResolvedCharges());
        lines.add(line);
        return ChargeCalculationResult.builder()
                .customerCharges(chargeResult.getCustomerCharges())
                .merchantCharges(chargeResult.getMerchantCharges().add(line.getAmount()))
                .resolvedCharges(List.copyOf(lines))
                .build();
    }

    /** applySystemCharges false: Finance asked for no system charges, so the fee resolver is never consulted. */
    private ChargeCalculationResult zeroCharges() {
        return ChargeCalculationResult.builder()
                .customerCharges(BigDecimal.ZERO)
                .merchantCharges(BigDecimal.ZERO)
                .resolvedCharges(List.of())
                .build();
    }

    private ChargeCalculationResult resolveCharges(PayoutRequestedEvent event, PayoutRoute route) {
        providers.require(route.getProviderCode());
        return charges.resolve(event.getMerchantServiceId(), event.getAmount());
    }

    private void requireRecipientAmount(PayoutRequestedEvent event, ChargeCalculationResult chargeResult) {
        if (chargeResult.getCustomerCharges().compareTo(event.getAmount()) >= 0) {
            throw new IllegalArgumentException("customer charges must be less than the payout amount");
        }
    }
}
