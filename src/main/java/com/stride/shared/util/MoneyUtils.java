package com.stride.shared.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import lombok.experimental.UtilityClass;

/**
 * Applies the shared rounding rules used when payment amounts are persisted or sent.
 * Both methods round toward positive infinity, including for negative amounts.
 */
@UtilityClass
public class MoneyUtils {

    /**
     * Rounds an amount up to a whole currency unit and returns it with two decimal places.
     * For example, 1.01 becomes 2.00.
     *
     * @param amount amount to round
     * @return amount rounded upward to a whole unit at scale two
     */
    public BigDecimal roundUpToWholeUnits(BigDecimal amount) {
        return roundUpToTwoDecimals(amount.setScale(0, RoundingMode.CEILING));
    }

    /**
     * Rounds an amount upward to two decimal places without changing its unit precision first.
     * For example, 1.001 becomes 1.01.
     *
     * @param amount amount to round
     * @return amount rounded upward to scale two
     */
    public BigDecimal roundUpToTwoDecimals(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.CEILING);
    }
}
