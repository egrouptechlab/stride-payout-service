package com.stride.shared.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class LogContextTest {
    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void putPayoutIdSetsTheMdcKeyAsAString() {
        LogContext.putPayoutId(42L);
        assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("42");
    }

    @Test
    void putPayoutIdWithNullClearsTheKey() {
        LogContext.putPayoutId(42L);
        LogContext.putPayoutId(null);
        assertThat(MDC.get(LogContext.PAYOUT_ID)).isNull();
    }

    @Test
    void withPayoutIdRestoresThePreviousValueOnClose() {
        LogContext.putPayoutId(1L);
        try (var ignored = LogContext.withPayoutId(2L)) {
            assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("2");
        }
        assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("1");
    }

    @Test
    void withPayoutIdRemovesTheKeyOnCloseWhenNothingWasSetBefore() {
        try (var ignored = LogContext.withPayoutId(2L)) {
            assertThat(MDC.get(LogContext.PAYOUT_ID)).isEqualTo("2");
        }
        assertThat(MDC.get(LogContext.PAYOUT_ID)).isNull();
    }
}
