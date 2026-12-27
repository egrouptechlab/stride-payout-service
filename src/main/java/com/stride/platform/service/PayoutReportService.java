package com.stride.platform.service;

import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.model.Payout;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.payout.service.PayoutLookupService;
import com.stride.platform.dto.PayoutReportFilterDto;
import com.stride.platform.dto.PayoutReportPageDto;
import com.stride.platform.dto.PayoutReportRowDto;
import com.stride.platform.dto.PayoutTotalDto;
import com.stride.platform.repository.PayoutReportRepository;
import com.stride.shared.dto.PageResponse;
import com.stride.shared.http.HttpPayloadSanitizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ops-facing payout report across every merchant, with merchant/service/account/provider names
 * already joined into each row. Not merchant-scoped: unlike the merchant self-service list, this
 * route takes {@code merchantId} as a real filter field, and a single payout, its attempts, and
 * its callbacks are each read by public ID alone - with no merchant-ownership check to apply.
 * A merchant's payout accounts are read by the merchant's ID, for the same reason.
 */
@Service
@RequiredArgsConstructor
public class PayoutReportService {
    /**
     * Destination types whose account is a phone number or a public paybill/till shortcode, never
     * masked: {@code destinationAccount} is a personal bank/I&amp;M account number only for every
     * other type.
     */
    private static final Set<String> UNMASKED_DESTINATION_TYPES = Set.of(
            "MOBILE_MONEY", "PESALINK_PHONE", "PAYBILL", "TILL");

    private final PayoutReportRepository payouts;
    private final PayoutAttemptRepository attemptRepository;
    private final ProviderPayoutCallbackRepository callbackRepository;
    private final PayoutChargeRepository chargeRepository;
    private final PayoutLookupService lookups;

    /**
     * A date-only bound is converted to a start/end-of-day {@code LocalDateTime} before it can
     * compare against {@code submittedAt}/{@code completedAt}: a {@code *To} date includes the
     * whole of that day, via an exclusive upper bound one day later. Days are EAT, the zone the
     * timestamps are read in ({@code TimeConfig.ZONE}). The per-currency totals use the same
     * bounds and filters as the page, over every matching row.
     */
    public PayoutReportPageDto list(PayoutReportFilterDto filters) {
        LocalDateTime submittedFrom = startOfDay(filters.getSubmittedFrom());
        LocalDateTime submittedTo = endOfDayExclusive(filters.getSubmittedTo());
        LocalDateTime completedFrom = startOfDay(filters.getCompletedFrom());
        LocalDateTime completedTo = endOfDayExclusive(filters.getCompletedTo());
        Page<PayoutReportRowDto> page = payouts.findAllWithFilters(filters,
                submittedFrom, submittedTo, completedFrom, completedTo,
                PageRequest.of(filters.getPage(), filters.getSize()));
        List<PayoutTotalDto> totals = payouts.sumByCurrency(filters, submittedFrom, submittedTo, completedFrom, completedTo);
        return new PayoutReportPageDto(PageResponse.of(page, this::maskDestinationAccount), totals);
    }

    private LocalDateTime startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    private LocalDateTime endOfDayExclusive(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay();
    }

    /** Reads one payout cross-merchant by its public ID; 404 if no such payout exists. */
    public PayoutReportRowDto get(UUID publicId) {
        return maskDestinationAccount(payouts.findRowByPublicId(publicId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found")));
    }

    /**
     * Masks a personal bank/I&amp;M account number before it ever leaves the service; a phone or
     * public paybill/till shortcode is returned whole. The raw number is never sent for a type
     * this masks - there is no separate unmasked field for ops to fall back on.
     */
    private PayoutReportRowDto maskDestinationAccount(PayoutReportRowDto row) {
        String type = row.getDestinationType() == null ? "" : row.getDestinationType().toUpperCase(Locale.ROOT);
        if (UNMASKED_DESTINATION_TYPES.contains(type) || row.getDestinationAccount() == null) {
            return row;
        }
        return new PayoutReportRowDto(row.getPayoutId(), row.getMerchantId(), row.getMerchantTradingName(),
                row.getMerchantCode(), row.getServiceCode(), row.getMerchantTransactionReference(),
                row.getDestinationType(), HttpPayloadSanitizer.maskPhoneNumber(row.getDestinationAccount()),
                row.getRecipientName(), row.getPayoutAccountIdentifier(), row.getPayoutAccountName(),
                row.getProviderCode(), row.getProviderName(), row.getAmount(), row.getCurrency(),
                row.getCustomerCharges(), row.getMerchantCharges(), row.getProviderRequestId(),
                row.getProviderTransactionId(), row.getCreatedAt(), row.getSubmittedAt(), row.getCompletedAt(),
                row.getUpdatedAt(), row.getStatus(), row.getStatusDescription(), row.getResultCode(),
                row.getResultDescription(), row.getPayoutType());
    }

    /**
     * Lists every provider submission for a payout, oldest first, cross-merchant by public ID. A
     * payout the dispatch worker has not yet picked up has none; this returns an empty list, not
     * an error.
     */
    public List<PayoutAttemptResponse> listAttempts(UUID publicId) {
        return attemptRepository.findAttemptResponsesByPayoutId(resolvePayout(publicId).getId());
    }

    /** Lists every provider callback received for a payout, in the order received, cross-merchant by public ID. */
    public List<PayoutCallbackResponse> listCallbacks(UUID publicId) {
        return callbackRepository.findByPayoutIdOrderByIdAsc(resolvePayout(publicId).getId()).stream()
                .map(this::buildCallbackResponse)
                .toList();
    }

    /** Lists a payout's applied charge lines, cross-merchant by public ID. */
    public List<PayoutChargeResponse> listCharges(UUID publicId) {
        return chargeRepository.findChargeResponsesByPayoutId(resolvePayout(publicId).getId());
    }

    /** Lists a merchant's assigned payout sources by merchant ID; 404 if no such merchant exists. */
    public List<MerchantPayoutAccountResponse> listAccounts(Long merchantId) {
        return lookups.listAccountsByMerchantId(merchantId);
    }

    public List<MerchantPayoutAccountResponse> listSystemAccounts() {
        return lookups.listSystemAccounts();
    }

    /** No merchant-ownership check: this route is cross-merchant by design. */
    private Payout resolvePayout(UUID publicId) {
        return payouts.findByPublicId(publicId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
    }

    private PayoutCallbackResponse buildCallbackResponse(ProviderPayoutCallback callback) {
        return new PayoutCallbackResponse(callback.getMessageType(), callback.getProviderRequestId(),
                callback.getProviderTransactionId(), callback.getResultCode(), callback.getDecision(),
                callback.getReasonCode(), callback.getCreatedAt());
    }
}
