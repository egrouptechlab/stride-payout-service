package com.stride.platform.dto;

import com.stride.payout.enums.ActiveStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Updates the editable destination fields of a merchant webhook endpoint. The event group is
 * fixed at creation because it forms part of the endpoint's unique identity.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantWebhookEndpointUpdateRequest {
    @NotBlank
    @Pattern(regexp = "^https://.*")
    private String url;
    private String signingSecretRef;
    @NotNull
    private ActiveStatus status;
}
