package com.stride.payout.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

/** Identity-owned currency facts; local availability is deliberately absent. */
@Getter
@Setter
public class IdentityCurrencyReference {
    @NotNull
    @Positive
    private Short id;
    @NotBlank
    @Pattern(regexp = "[A-Z]{3}")
    private String currencyCode;
    @NotBlank
    @Pattern(regexp = "[0-9]{3}")
    private String numericCode;
    @NotBlank
    private String name;
}
