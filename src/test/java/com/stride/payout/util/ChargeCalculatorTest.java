package com.stride.payout.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.FeeType;
import com.stride.payout.enums.PaidBy;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlanTier;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChargeCalculatorTest {
    private ChargeType chargeType(long id, PaidBy paidBy, long feePlanId) {
        ChargeType type = new ChargeType();
        type.setId(id);
        type.setCode("FEE_" + id);
        type.setCategory(ChargeCategory.REVENUE);
        type.setLedgerAccountCode("LEDGER");
        type.setCalculationBase(CalculationBase.AMOUNT);
        type.setMandatory(true);
        type.setDefaultFeePlanId(feePlanId);
        type.setDefaultPaidBy(paidBy);
        type.setSortOrder((short) id);
        type.setStatus(ActiveStatus.ACTIVE);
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
    void calculateTotalsAMandatoryMerchantPaidChargeAgainstItsFlatTier() {
        ChargeType merchantFee = chargeType(1L, PaidBy.MERCHANT, 10L);

        ChargeCalculationResult result = ChargeCalculator.calculate(new BigDecimal("100.00"),
                List.of(merchantFee), List.of(), Map.of(10L, List.of(flatTier(10L, new BigDecimal("15.00")))));

        assertThat(result.getCustomerCharges()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.getMerchantCharges()).isEqualByComparingTo(new BigDecimal("15.00"));
    }

    @Test
    void calculateRejectsAChargeTypeResolvedAsCustomerPaid() {
        ChargeType customerFee = chargeType(2L, PaidBy.CUSTOMER, 20L);

        assertThatThrownBy(() -> ChargeCalculator.calculate(new BigDecimal("100.00"),
                List.of(customerFee), List.of(), Map.of(20L, List.of(flatTier(20L, new BigDecimal("15.00"))))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must not be paid by the customer");
    }
}
