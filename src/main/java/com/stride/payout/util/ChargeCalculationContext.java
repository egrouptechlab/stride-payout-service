package com.stride.payout.util;

import com.stride.payout.model.FeePlanTier;
import com.stride.payout.model.MerchantServiceCharge;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Value;
import lombok.AllArgsConstructor;

/** Configuration and previously computed amounts for one charge calculation. */
@Value
@AllArgsConstructor
class ChargeCalculationContext {
    BigDecimal amount;
    Map<Long, MerchantServiceCharge> configuredByChargeTypeId;
    Map<Long, List<FeePlanTier>> tiersByFeePlanId;
    Map<Long, BigDecimal> computedByChargeTypeId;

    ChargeCalculationContext(BigDecimal amount,
            Map<Long, MerchantServiceCharge> configuredByChargeTypeId,
            Map<Long, List<FeePlanTier>> tiersByFeePlanId) {
        this(amount, configuredByChargeTypeId, tiersByFeePlanId, new HashMap<>());
    }
}
