package com.stride.payout.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.stride.payout.enums.PayoutType;
import org.junit.jupiter.api.Test;

class PayoutTest {
    @Test
    void defaultsToPayoutType() {
        assertThat(new Payout().getPayoutType()).isEqualTo(PayoutType.PAYOUT);
    }
}
