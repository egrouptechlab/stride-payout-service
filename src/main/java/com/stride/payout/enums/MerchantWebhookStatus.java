package com.stride.payout.enums;

import lombok.Getter;

/**
 * {@link #FAILED} is retryable and carries a {@code next_attempt_at}; {@link #DEAD} is terminal,
 * reached only once {@code max_attempts} is exhausted, and is never picked up again. Each state
 * carries a fixed description written to {@code status_description}; a delivery failure is
 * appended to it by {@link #describe(String)}.
 */
@Getter
public enum MerchantWebhookStatus {
    PENDING("Awaiting delivery to the merchant"),
    DELIVERED("Delivered to the merchant"),
    FAILED("Delivery failed; retry scheduled"),
    DEAD("Delivery abandoned after the maximum attempts");

    /** {@code merchant_webhook.status_description} is {@code varchar(255)}. */
    private static final int MAX_DESCRIPTION_LENGTH = 255;

    private final String description;

    MerchantWebhookStatus(String description) {
        this.description = description;
    }

    /** The description, followed by {@code ": detail"} when given, cut to fit the column. */
    public String describe(String detail) {
        String text = detail == null ? description : description + ": " + detail;
        return text.length() <= MAX_DESCRIPTION_LENGTH ? text : text.substring(0, MAX_DESCRIPTION_LENGTH);
    }
}
