package com.stride.payout.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.stride.payout.enums.PayoutType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/**
 * Merchant input for a payout. The merchant transaction ID is the retry key; the
 * service and source account are resolved within the authenticated merchant's configuration.
 * A successful submission response reports current processing state, not recipient settlement.
 * {@code payoutId}, {@code quotedCustomerCharges} and {@code quotedMerchantCharges} are Finance's
 * own fields: set when Finance forwards a merchant request after quoting and reserving it, absent
 * on a direct call to {@code /payout/quote}. They are required on {@code POST /payout} only; that
 * is enforced by the controller, not here, since this type is shared with the quote endpoint.
 */
@Getter
@Setter
public class CreatePayoutRequest {
    @NotBlank
    private String merchantTransactionId;
    private String serviceCode;
    /**
     * The payout source by its own number (payout_account.identifier: the B2C/B2B shortcode or
     * bank account number), resolved against the merchant's own assignments. Required, except on a
     * system {@code REFUND}, which leaves from the system merchant's single B2C account. A system
     * {@code PLATFORM_PAYMENT} must name it, among the system merchant's own assigned accounts.
     */
    @Size(max = 40)
    private String payoutAccountIdentifier;
    @NotBlank
    private String method = "mpesa";
    /**
     * Required, except on a {@code REVERSAL}: a reversal goes back to whoever paid the original
     * transaction, named by {@code accountReference}, and a C2B payer's number is only a hash.
     */
    @JsonAlias("phone")
    private String recipientIdentifier;
    private String recipientName;
    @NotNull
    private BigDecimal amount;
    @NotBlank
    private String currency;
    @NotBlank
    private String reference;
    private String bankCode;
    private String accountReference;
    private UUID payoutId;
    private BigDecimal quotedCustomerCharges;
    private BigDecimal quotedMerchantCharges;
    private PayoutType type;
    /**
     * Finance's instruction: {@code false} prices none of the {@code charge_type} charges except the
     * provider category. Absent means {@code true}.
     */
    private Boolean applySystemCharges;
    /** Finance's instruction: {@code false} leaves out the provider tariff line. Absent means {@code true}. */
    private Boolean applyProviderCharges;

    @JsonIgnore
    public boolean isSystemChargesApplied() {
        return !Boolean.FALSE.equals(applySystemCharges);
    }

    @JsonIgnore
    public boolean isProviderChargesApplied() {
        return !Boolean.FALSE.equals(applyProviderCharges);
    }

    @JsonIgnore
    @AssertTrue(message = "recipientIdentifier is required")
    public boolean isRecipientGivenUnlessReversal() {
        return type == PayoutType.REVERSAL || (recipientIdentifier != null && !recipientIdentifier.isBlank());
    }
}
