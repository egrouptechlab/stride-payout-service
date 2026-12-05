package com.stride.payout.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PayoutRequestFingerprintTest {
    private PayoutRequestedEvent event(PayoutType type) {
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setMerchantId(1L);
        event.setMerchantServiceId(2L);
        event.setPayoutAccountId(3L);
        event.setOriginReference("origin-1");
        event.setMethod("mpesa");
        event.setAmount(new BigDecimal("100.00"));
        event.setCurrency("KES");
        event.setReference("invoice-1");
        event.setType(type);
        return event;
    }

    @Test
    void sameTypeYieldsTheSameFingerprint() {
        byte[] first = PayoutRequestFingerprint.computeFingerprint(event(PayoutType.PAYOUT), "0712345678");
        byte[] second = PayoutRequestFingerprint.computeFingerprint(event(PayoutType.PAYOUT), "0712345678");
        assertThat(first).isEqualTo(second);
    }

    @Test
    void differentTypeYieldsADifferentFingerprint() {
        byte[] payout = PayoutRequestFingerprint.computeFingerprint(event(PayoutType.PAYOUT), "0712345678");
        byte[] refund = PayoutRequestFingerprint.computeFingerprint(event(PayoutType.REFUND), "0712345678");
        assertThat(refund).isNotEqualTo(payout);
    }
}
