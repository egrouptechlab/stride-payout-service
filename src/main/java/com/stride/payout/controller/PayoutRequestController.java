package com.stride.payout.controller;

import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.MerchantServiceResponse;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.dto.PayoutFilterDto;
import com.stride.payout.dto.PayoutQuoteResponse;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.shared.config.security.FinanceSystemAuthentication;
import com.stride.shared.dto.PageResponse;
import com.stride.shared.dto.TokenClaims;
import com.stride.payout.service.PayoutLookupService;
import com.stride.payout.service.PayoutRequestService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Exposes B2C submission and status reads for merchants authenticated through the trusted proxy.
 * Both routes derive merchant ownership from the organization claim, as Collection's request API
 * does; a caller cannot choose another merchant in the request body.
 */
@RestController
@RequestMapping("/payout")
@RequiredArgsConstructor
public class PayoutRequestController {
    private final PayoutRequestService requests;
    private final PayoutLookupService lookups;

    /**
     * Submits a merchant request using the organization ID from trusted authentication details.
     * HTTP 202 reports an accepted workflow, not provider settlement. {@code payoutId} and the
     * quoted charges are Finance's own fields, forwarded from an earlier {@code /payout/quote}
     * call; they are required here even though {@link CreatePayoutRequest} is shared with quote,
     * where they do not yet exist.
     */
    @PostMapping
    public ResponseEntity<PayoutRequestResponse> create(@Valid @RequestBody CreatePayoutRequest request,
            Authentication authentication) {
        Long organisationId = organisationIdOrNull(authentication);
        requireQuotedFields(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(requests.create(organisationId, request));
    }

    private void requireQuotedFields(CreatePayoutRequest request) {
        if (request.getPayoutId() == null || request.getQuotedCustomerCharges() == null
                || request.getQuotedMerchantCharges() == null) {
            throw new IllegalArgumentException("payoutId and quoted charges are required");
        }
    }

    /**
     * Prices a request exactly as {@code create} would, without saving anything. Finance calls
     * this to price a payout and hold its total before the actual request is forwarded here.
     */
    @PostMapping("/quote")
    public ResponseEntity<PayoutQuoteResponse> quote(@Valid @RequestBody CreatePayoutRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(requests.quote(organisationIdOrNull(authentication), request));
    }

    /**
     * Reads a payout by public ID after the request service verifies merchant ownership. A valid
     * ID belonging to another merchant is returned as not found. Finance's system caller (token, no
     * merchant headers) may read only the system merchant's payouts, so it can confirm whether a
     * refund or reversal it re-forwarded was saved; every other read stays closed to it.
     */
    @GetMapping("/{payoutId}")
    public PayoutSummaryResponse getPayout(@PathVariable UUID payoutId, Authentication authentication) {
        if (authentication instanceof FinanceSystemAuthentication) {
            return lookups.getSystemPayout(payoutId);
        }
        return lookups.getPayout(organisationId(authentication), payoutId);
    }

    /**
     * Lists the caller's own payouts against the given filter/pagination criteria.
     */
    @GetMapping
    public PageResponse<PayoutSummaryResponse> listPayouts(@Valid PayoutFilterDto filters, Authentication authentication) {
        return lookups.listPayouts(organisationId(authentication), filters);
    }

    /**
     * Lists the caller's own payout's provider submissions, oldest first.
     */
    @GetMapping("/{payoutId}/attempts")
    public List<PayoutAttemptResponse> listAttempts(@PathVariable UUID payoutId, Authentication authentication) {
        return lookups.listAttempts(organisationId(authentication), payoutId);
    }

    /**
     * Lists the caller's own payout's applied charge lines.
     */
    @GetMapping("/{payoutId}/charges")
    public List<PayoutChargeResponse> listCharges(@PathVariable UUID payoutId, Authentication authentication) {
        return lookups.listCharges(organisationId(authentication), payoutId);
    }

    /**
     * Lists the caller's own merchant's assigned payout sources.
     */
    @GetMapping("/accounts")
    public List<MerchantPayoutAccountResponse> listAccounts(Authentication authentication) {
        return lookups.listAccounts(organisationId(authentication));
    }

    /**
     * Lists the caller's own merchant's payout services, for the portal's service-code picker on a
     * new payout - a merchant-owned request must name one ({@link
     * com.stride.payout.service.PayoutRequestService#create}).
     */
    @GetMapping("/services")
    public List<MerchantServiceResponse> listServices(Authentication authentication) {
        return lookups.listServices(organisationId(authentication));
    }

    /**
     * Lists the caller's own payout's provider callbacks, in the order received.
     */
    @GetMapping("/{payoutId}/callbacks")
    public List<PayoutCallbackResponse> listCallbacks(@PathVariable UUID payoutId, Authentication authentication) {
        return lookups.listCallbacks(organisationId(authentication), payoutId);
    }

    /** Null for Finance's own system calls, which carry no merchant; every other caller needs the claim. */
    private Long organisationIdOrNull(Authentication authentication) {
        return authentication instanceof FinanceSystemAuthentication ? null : organisationId(authentication);
    }

    private Long organisationId(Authentication authentication) {
        if (authentication == null || !(authentication.getDetails() instanceof TokenClaims claims) || claims.getOrganisationId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant organisation claim required");
        }
        return claims.getOrganisationId();
    }
}
