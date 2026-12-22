package com.stride.platform.dto;

import com.stride.payout.enums.ActiveStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Dashboard representation of a merchant webhook destination. It exposes the reference used to
 * find its signing secret without returning the secret value itself.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantWebhookEndpointDto {
    private Long id;
    private Long merchantId;
    private String eventGroup;
    private String url;
    private String signingSecretRef;
    private ActiveStatus status;
}
