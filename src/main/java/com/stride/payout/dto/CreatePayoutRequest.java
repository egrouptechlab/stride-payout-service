package com.stride.payout.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

/**
 * Merchant input for a payout. The merchant transaction ID is the retry key; the
 * service and source account are resolved within the authenticated merchant's configuration.
 * A successful submission response reports current processing state, not recipient settlement.
 */
@Getter
@Setter
public class CreatePayoutRequest {
    @NotBlank private String merchantTransactionId;
    @NotBlank private String serviceCode;
    @NotNull private Long payoutAccountId;
    @NotBlank private String method = "mpesa";
    @JsonAlias("phone") @NotBlank private String recipientIdentifier;
    private String recipientName;
    @NotNull private BigDecimal amount;
    @NotBlank private String currency;
    @NotBlank private String reference;
    private String bankCode;
    private String accountReference;
}
