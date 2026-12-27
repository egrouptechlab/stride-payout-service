package com.stride.payout.dto;

import com.stride.payout.enums.PayoutStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Merchant-scoped search criteria for listing payouts. Merchant ownership always comes from the
 * caller's claims, never from this DTO - there is no merchant field here for a caller to bind a
 * value into.
 */
@Getter
@Setter
public class PayoutFilterDto {
    private PayoutStatus status;
    private String destinationType;
    /** The payout source's own number (payout_account.identifier); only narrows the caller's rows. */
    private String payoutAccountIdentifier;
    private String serviceCode;
    private String merchantTransactionId;
    /** The recipient's own number/account as given at submission (payout.destinationAccount). */
    private String destinationAccount;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate submittedFrom;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate submittedTo;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate completedFrom;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate completedTo;

    private BigDecimal minAmount;
    private BigDecimal maxAmount;

    @Min(0)
    private int page = 0;

    @Min(1)
    @Max(100)
    private int size = 20;
}
