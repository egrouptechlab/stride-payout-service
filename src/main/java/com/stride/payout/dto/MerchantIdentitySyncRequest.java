package com.stride.payout.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Identity's snapshot of a merchant, upserted into Payout by organisation ID. */
@Getter
@Setter
public class MerchantIdentitySyncRequest {
    @NotBlank
    @Size(max = 150)
    private String tradingName;
    @Email
    @Size(max = 254)
    private String email;
    @NotBlank
    @Size(max = 30)
    private String countryCode;
    @NotBlank
    @Size(max = 3)
    private String currencyCode;
    @NotBlank
    @Size(max = 30)
    private String identityStatus;
}
