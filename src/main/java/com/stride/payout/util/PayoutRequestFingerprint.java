package com.stride.payout.util;

import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import java.math.RoundingMode;
import java.util.Locale;
import lombok.experimental.UtilityClass;

/**
 * Hashes the payout details behind a merchant origin reference for idempotent replay checks.
 * Each value is length-prefixed before hashing, so adjacent fields cannot form the same byte
 * sequence through concatenation. Amounts use scale two and method names use a stable locale.
 */
@UtilityClass
public class PayoutRequestFingerprint {
    /**
     * Hashes canonical request details and the provider-normalized recipient. Reusing an origin
     * reference with changed details yields a different hash and is rejected before dispatch.
     */
    public byte[] fingerprint(PayoutRequestedEvent event, String recipient) {
        StringBuilder canonical = new StringBuilder();
        add(canonical, event.getMerchantId().toString());
        add(canonical, event.getMerchantServiceId().toString());
        add(canonical, event.getPayoutAccountId().toString());
        add(canonical, event.getOriginReference());
        add(canonical, event.getMethod().toLowerCase(Locale.ROOT));
        add(canonical, recipient);
        add(canonical, event.getRecipientName() == null ? "" : event.getRecipientName());
        add(canonical, event.getAmount().setScale(2, RoundingMode.UNNECESSARY).toPlainString());
        add(canonical, event.getCurrency());
        add(canonical, event.getReference());
        return DigestUtils.sha256(canonical.toString());
    }

    private void add(StringBuilder target, String value) {
        target.append(value.length()).append(':').append(value);
    }
}
