package com.stride.payout.util;

import com.stride.payout.enums.PayoutType;
import com.stride.payout.provider.spi.PayoutDestination;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import java.math.RoundingMode;
import java.util.HexFormat;
import java.util.Objects;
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
     * {@code type} is included only when it isn't the default {@code PAYOUT}, so a fingerprint
     * stored before that field existed still matches a replay that also doesn't set it.
     */
    public byte[] computeFingerprint(PayoutRequestedEvent event, String recipient) {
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
        if (event.getType() != null && event.getType() != PayoutType.PAYOUT) {
            add(canonical, event.getType().name());
        }
        return DigestUtils.sha256(canonical.toString());
    }

    /**
     * Adds the bank code and account reference only when the destination has them, so requests
     * without them keep the fingerprint already stored.
     */
    public byte[] computeFingerprint(PayoutRequestedEvent event, PayoutDestination destination) {
        byte[] base = computeFingerprint(event, destination.getRecipientIdentifier());
        if (destination.getBankCode() == null && destination.getDestinationReference() == null) {
            return base;
        }
        StringBuilder extended = new StringBuilder(HexFormat.of().formatHex(base));
        add(extended, Objects.toString(destination.getBankCode(), ""));
        add(extended, Objects.toString(destination.getDestinationReference(), ""));
        return DigestUtils.sha256(extended.toString());
    }

    private void add(StringBuilder target, String value) {
        target.append(value.length()).append(':').append(value);
    }
}
