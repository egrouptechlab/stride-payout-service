package com.stride.payout.service.webhook;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One delivery try's outcome; {@code httpStatus} is absent on a timeout or transport failure. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class WebhookDeliveryResult {
    private Short httpStatus;
    private int responseMs;
    private String errorMessage;

    public boolean isSuccess() {
        return httpStatus != null && httpStatus >= 200 && httpStatus < 300;
    }
}
