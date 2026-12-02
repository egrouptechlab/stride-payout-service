package com.stride.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Registers an HTTPS webhook destination for a merchant event group.
 * signingSecretRef identifies an external secret, not the signing key itself.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public final class MerchantWebhookEndpointCreateRequest {
    @NotBlank
    private String eventGroup;
    @NotBlank
    @Pattern(regexp = "^https://.*")
    private String url;
    private String signingSecretRef;
}
