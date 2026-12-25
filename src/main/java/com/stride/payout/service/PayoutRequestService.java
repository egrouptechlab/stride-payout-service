package com.stride.payout.service;

import static com.stride.payout.constants.PayoutConstants.B2C_SHORTCODE_ACCOUNT_TYPE;
import static com.stride.payout.constants.PayoutConstants.SYSTEM_REFUND_SERVICE_CODE;
import static com.stride.payout.constants.PayoutConstants.SYSTEM_REVERSAL_SERVICE_CODE;
import static com.stride.payout.constants.PayoutConstants.SYSTEM_PLATFORM_PAYMENT_SERVICE_CODE;

import com.stride.payout.dto.ChargeCalculationResult;
import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutQuoteResponse;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.PayoutAccountStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.shared.dto.ErrorCode;
import com.stride.shared.exception.PayoutRefusalException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves the merchant from the caller's organisation claim and translates API input into the
 * internal request shape {@link PayoutDispatchService} accepts. The service code is scoped to
 * that merchant. Read-only lookups (get-by-id, list, per-payout detail) live in
 * {@link PayoutLookupService}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayoutRequestService {
    private final MerchantRepository merchants;
    private final MerchantServiceRepository services;
    private final PayoutRepository payouts;
    private final PayoutDispatchService dispatch;
    private final MerchantPayoutAccountRepository assignments;
    private final PayoutAccountRepository accounts;

    @Value("${app.payout.merchant-creation.enabled:false}")
    private boolean merchantCreationEnabled;

    /**
     * Gates new payouts for the platform merchant (Stride, the merchant flagged {@code is_system}),
     * apart from every other merchant's. Unset, it follows {@code merchant-creation.enabled}, so an
     * environment behaves as before until it is set.
     */
    @Value("${app.payout.platform-merchant-creation.enabled:${app.payout.merchant-creation.enabled:false}}")
    private boolean platformMerchantCreationEnabled;

    /**
     * Creates or replays a B2C request using the merchant transaction ID as its retry key.
     * The response reports current state, which may still be awaiting a provider callback.
     *
     * <p>A replay of a payout already saved is answered from that payout without the checks that
     * depend on configuration which may have changed since (the creation switch, the service-code
     * lookup and the payout-account assignment): Finance re-forwards a request whose first answer
     * it lost, and refusing it now would read to Finance as "nothing was saved" while the payout is
     * in flight. The replay still goes through {@link PayoutDispatchService}'s replay checks, so a
     * different {@code payoutId} is 409 {@code PAYOUT_ID_CONFLICT} and changed details are refused
     * as before. Only a request with no saved payout gets the full pre-checks.</p>
     */
    public PayoutRequestResponse create(@Nullable Long organisationId, CreatePayoutRequest request) {
        Merchant merchant = resolveCaller(organisationId, request);
        PayoutRequestedEvent event = payouts.findByMerchantIdAndMerchantTransactionReference(
                merchant.getId(), request.getMerchantTransactionId())
                .flatMap(stored -> buildReplayEvent(merchant, stored, request))
                .orElseGet(() -> buildNewRequestEvent(merchant, request));
        dispatch.accept(event);
        Payout payout = payouts.findByMerchantIdAndMerchantTransactionReference(
                merchant.getId(), request.getMerchantTransactionId()).orElseThrow();
        return buildResponse(payout);
    }

    private PayoutRequestedEvent buildNewRequestEvent(Merchant merchant, CreatePayoutRequest request) {
        requireMerchantCreationEnabled(merchant, request);
        PreparedPayoutRequest prepared = prepareFor(merchant, request);
        return toEvent(merchant, prepared.getService().getId(), prepared.getPayoutAccountId(), request);
    }

    /**
     * Builds a replay's event from the service and payout account the stored payout was created
     * with, when the request still names that same service code and account identifier. Those
     * rows are read by the IDs stored on the payout, never re-resolved from current assignments,
     * so the replay's fingerprint matches after configuration has changed. A request naming a
     * different service or account is not this payout's replay: it takes the new-request path,
     * where the pre-checks or the fingerprint refuse it exactly as before. A system refund names
     * no account, so its replay always keeps the stored one: re-resolving the system merchant's
     * single B2C account could refuse a payout already in flight after the assignment changed.
     */
    private Optional<PayoutRequestedEvent> buildReplayEvent(Merchant merchant, Payout stored, CreatePayoutRequest request) {
        boolean sameService = services.findById(stored.getMerchantServiceId())
                .map(MerchantService::getServiceCode)
                .filter(code -> code.equals(request.getServiceCode()))
                .isPresent();
        boolean sameAccount = isSystemRefundWithoutAccount(merchant, request)
                || request.getPayoutAccountIdentifier() != null
                        && accounts.findById(stored.getPayoutAccountId())
                                .map(PayoutAccount::getIdentifier)
                                .filter(identifier -> identifier.equals(request.getPayoutAccountIdentifier().strip()))
                                .isPresent();
        if (!sameService || !sameAccount) {
            log.info("[Payout][ReplayDetailsDiffer] Saved payout found but the request names another service "
                    + "or payout account; checking it as a new request. merchantId={}, merchantTransactionId={}",
                    merchant.getId(), request.getMerchantTransactionId());
            return Optional.empty();
        }
        return Optional.of(toEvent(merchant, stored.getMerchantServiceId(), stored.getPayoutAccountId(), request));
    }

    private boolean isSystemRefundWithoutAccount(Merchant merchant, CreatePayoutRequest request) {
        return merchant.isSystem() && request.getType() == PayoutType.REFUND
                && (request.getPayoutAccountIdentifier() == null || request.getPayoutAccountIdentifier().isBlank());
    }

    /**
     * Prices a request exactly as {@code create} would, applying the same pre-checks and calling
     * {@link PayoutDispatchService#quote}, but saves nothing. {@code existingPayoutId} is set only
     * when the merchant transaction ID already has a saved payout, so Finance can tell a replay
     * from a brand-new request before it holds any funds.
     */
    public PayoutQuoteResponse quote(@Nullable Long organisationId, CreatePayoutRequest request) {
        Merchant merchant = resolveCaller(organisationId, request);
        requireMerchantCreationEnabled(merchant, request);
        PreparedPayoutRequest prepared = prepareFor(merchant, request);
        MerchantService service = prepared.getService();
        Long payoutAccountId = prepared.getPayoutAccountId();
        ChargeCalculationResult chargeResult = dispatch.quote(
                toEvent(merchant, service.getId(), payoutAccountId, request));
        UUID existingPayoutId = payouts.findByMerchantIdAndMerchantTransactionReference(
                merchant.getId(), request.getMerchantTransactionId())
                .map(Payout::getPublicId).orElse(null);
        return buildQuoteResponse(request, prepared, chargeResult, existingPayoutId);
    }

    /**
     * Prices a request for an already-resolved Merchant, the same way {@link #quote} prices one
     * for an organisation-authenticated caller — used by the ops retry action.
     */
    public ChargeCalculationResult quoteForMerchant(Merchant merchant, CreatePayoutRequest request) {
        requireMerchantCreationEnabled(merchant, request);
        PreparedPayoutRequest prepared = prepareFor(merchant, request);
        return dispatch.quote(toEvent(merchant, prepared.getService().getId(), prepared.getPayoutAccountId(), request));
    }

    private PayoutQuoteResponse buildQuoteResponse(CreatePayoutRequest request,
            PreparedPayoutRequest prepared, ChargeCalculationResult chargeResult, UUID existingPayoutId) {
        return PayoutQuoteResponse.builder()
                .organisationId(prepared.getMerchant().getOrganisationId())
                .merchantId(prepared.getMerchant().getId())
                .merchantServiceId(prepared.getService().getId())
                .payoutAccountId(prepared.getPayoutAccountId())
                .amount(request.getAmount())
                .currency(request.getCurrency())
                .customerCharges(chargeResult.getCustomerCharges())
                .merchantCharges(chargeResult.getMerchantCharges())
                .recipientAmount(request.getAmount().subtract(chargeResult.getCustomerCharges()))
                .totalDebit(request.getAmount().add(chargeResult.getMerchantCharges()))
                .existingPayoutId(existingPayoutId)
                .merchantName(prepared.getMerchant().getTradingName())
                .payoutAccountName(accounts.findById(prepared.getPayoutAccountId())
                        .map(account -> account.getName() != null && !account.getName().isBlank()
                                ? account.getName()
                                : account.getIdentifier())
                        .orElse(null))
                .build();
    }

    /** Resolves the service code and payout account identifier against the merchant's current setup. */
    private PreparedPayoutRequest prepareFor(Merchant merchant, CreatePayoutRequest request) {
        var service = services.findByMerchantIdAndServiceCode(merchant.getId(), request.getServiceCode())
                .orElseThrow(() -> createUnknownServiceException(merchant, request));
        Long payoutAccountId = resolvePayoutAccountId(merchant, request);
        return new PreparedPayoutRequest(merchant, service, payoutAccountId);
    }

    /**
     * Refuses a new payout while creation is switched off for this merchant: the platform merchant
     * has its own switch, so Stride's reversals, refunds and platform payments can be turned on or
     * off apart from other merchants' payouts.
     */
    private void requireMerchantCreationEnabled(Merchant merchant, CreatePayoutRequest request) {
        if (merchant.isSystem()) {
            if (!platformMerchantCreationEnabled) {
                log.warn("[Payout][PlatformMerchantCreationDisabled] Request refused before anything was saved; "
                        + "platform merchant payout creation is switched off. merchantId={}, type={}, "
                        + "merchantTransactionId={}",
                        merchant.getId(), request.getType(), request.getMerchantTransactionId());
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "platform merchant payout creation is disabled");
            }
            return;
        }
        if (!merchantCreationEnabled) {
            log.warn("[Payout][CreationDisabled] Request refused before anything was saved; merchant payout "
                    + "creation is switched off. organisationId={}, merchantTransactionId={}",
                    merchant.getOrganisationId(), request.getMerchantTransactionId());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "merchant payout creation is disabled");
        }
    }

    /**
     * A request carrying a merchant organisation belongs to that merchant and must name a service.
     * One without (Finance's token only) belongs to the system merchant, whose service is found by
     * the request's type: REFUND uses the refund service, REVERSAL the reversal service, PLATFORM_PAYMENT
     * the platform payment service (and names its own source account). Any other
     * type, or none, is a 400 before anything is looked up or saved: the system merchant sends
     * nothing else.
     */
    private Merchant resolveCaller(Long organisationId, CreatePayoutRequest request) {
        if (organisationId != null) {
            if (request.getServiceCode() == null || request.getServiceCode().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "serviceCode is required");
            }
            return resolveMerchant(organisationId, request);
        }
        if (systemServiceCode(request.getType()) == null) {
            log.warn("[Payout][SystemTypeRefused] System request refused before anything was saved; type must be "
                    + "REFUND, REVERSAL or PLATFORM_PAYMENT. type={}, merchantTransactionId={}",
                    request.getType(), request.getMerchantTransactionId());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "a request with no merchant headers must have type REFUND, REVERSAL or PLATFORM_PAYMENT");
        }
        Merchant systemMerchant = merchants.findBySystemTrue().orElseThrow(() -> {
            log.error("[Payout][NoSystemMerchant] System payout refused before anything was saved; no merchant "
                    + "is flagged is_system. merchantTransactionId={}", request.getMerchantTransactionId());
            return new ResponseStatusException(HttpStatus.CONFLICT, "system merchant not configured");
        });
        request.setServiceCode(systemServiceCode(request.getType()));
        return systemMerchant;
    }

    /** The system merchant's service code for a type it may send, or null for a type it may not. */
    private String systemServiceCode(PayoutType type) {
        if (type == null) return null;
        return switch (type) {
            case REFUND -> SYSTEM_REFUND_SERVICE_CODE;
            case REVERSAL -> SYSTEM_REVERSAL_SERVICE_CODE;
            case PLATFORM_PAYMENT -> SYSTEM_PLATFORM_PAYMENT_SERVICE_CODE;
            case PAYOUT -> null;
        };
    }

    private Merchant resolveMerchant(Long organisationId, CreatePayoutRequest request) {
        return merchants.findByOrganisationId(organisationId).orElseThrow(() -> {
            log.warn("[Payout][UnknownMerchant] Request refused before anything was saved; no merchant found "
                    + "for this organisation. organisationId={}, merchantTransactionId={}",
                    organisationId, request.getMerchantTransactionId());
            return new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant not found");
        });
    }

    private PayoutRefusalException createUnknownServiceException(Merchant merchant, CreatePayoutRequest request) {
        log.warn("[Payout][UnknownService] Request refused before anything was saved; merchant has no such "
                + "service. merchantId={}, serviceCode={}, merchantTransactionId={}",
                merchant.getId(), request.getServiceCode(), request.getMerchantTransactionId());
        return new PayoutRefusalException(HttpStatus.BAD_REQUEST, "unknown payout service",
                ErrorCode.UNKNOWN_PAYOUT_SERVICE);
    }

    /**
     * Resolves {@code payoutAccountIdentifier} to the internal payout_account id, only ever from
     * the merchant's own assignments. An identifier shared by two assigned accounts on different
     * providers is never guessed. Assignment and status checks stay in
     * {@link PayoutEligibilityResolver}, so the event and its replay fingerprint are unchanged.
     */
    private Long resolvePayoutAccountId(Merchant merchant, CreatePayoutRequest request) {
        String identifier = request.getPayoutAccountIdentifier() == null
                ? ""
                : request.getPayoutAccountIdentifier().strip();
        if (identifier.isEmpty()) {
            if (merchant.isSystem() && request.getType() == PayoutType.REFUND) {
                return resolveSystemRefundAccountId(merchant, request);
            }
            log.warn("[Payout][MissingAccount] Request refused before anything was saved; no "
                    + "payoutAccountIdentifier. merchantId={}, merchantTransactionId={}",
                    merchant.getId(), request.getMerchantTransactionId());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "payoutAccountIdentifier is required");
        }
        List<Long> assigned = assignments.findByMerchantId(merchant.getId()).stream()
                .map(MerchantPayoutAccount::getPayoutAccountId).distinct().toList();
        List<PayoutAccount> matches = assigned.isEmpty()
                ? List.of()
                : accounts.findAllById(assigned).stream()
                        .filter(account -> identifier.equals(account.getIdentifier())).toList();
        if (matches.isEmpty()) {
            throw createUnknownAccountException(merchant, request, identifier);
        }
        if (matches.size() > 1) {
            throw createInvalidAccountException("payoutAccountIdentifier matches more than one payout account", merchant, request,
                    identifier);
        }
        return matches.getFirst().getId();
    }

    /** A system refund names no account: it leaves from the system merchant's one active B2C shortcode. */
    private Long resolveSystemRefundAccountId(Merchant merchant, CreatePayoutRequest request) {
        List<Long> assigned = assignments.findByMerchantId(merchant.getId()).stream()
                .filter(assignment -> assignment.getStatus() == ActiveStatus.ACTIVE)
                .map(MerchantPayoutAccount::getPayoutAccountId).distinct().toList();
        List<PayoutAccount> b2cAccounts = assigned.isEmpty()
                ? List.of()
                : accounts.findAllById(assigned).stream()
                        .filter(account -> account.getStatus() == PayoutAccountStatus.ACTIVE
                                && B2C_SHORTCODE_ACCOUNT_TYPE.equals(account.getAccountType()))
                        .toList();
        if (b2cAccounts.size() != 1) {
            log.error("[Payout][NoSystemRefundAccount] System refund refused before anything was saved; the "
                    + "system merchant needs exactly one active B2C_SHORTCODE account but has {}. "
                    + "merchantId={}, merchantTransactionId={}",
                    b2cAccounts.size(), merchant.getId(), request.getMerchantTransactionId());
            throw new ResponseStatusException(HttpStatus.CONFLICT, "system refund account not configured");
        }
        return b2cAccounts.getFirst().getId();
    }

    private ResponseStatusException createInvalidAccountException(String reason, Merchant merchant, CreatePayoutRequest request,
            String payoutAccountIdentifier) {
        log.warn("[Payout][InvalidAccount] Request refused before anything was saved; reason={}. merchantId={}, "
                + "payoutAccountIdentifier={}, merchantTransactionId={}",
                reason, merchant.getId(), payoutAccountIdentifier, request.getMerchantTransactionId());
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    /**
     * Unlike an ambiguous match ({@link #createInvalidAccountException}), nothing is assigned at all: a
     * single, mechanical fix (assign the account) resolves it, so this carries {@link
     * ErrorCode#UNKNOWN_PAYOUT_ACCOUNT} for callers that treat it as retryable once fixed.
     */
    private PayoutRefusalException createUnknownAccountException(Merchant merchant, CreatePayoutRequest request,
            String payoutAccountIdentifier) {
        log.warn("[Payout][InvalidAccount] Request refused before anything was saved; reason={}. merchantId={}, "
                + "payoutAccountIdentifier={}, merchantTransactionId={}",
                PayoutEligibilityResolver.UNKNOWN_PAYOUT_ACCOUNT, merchant.getId(), payoutAccountIdentifier,
                request.getMerchantTransactionId());
        return new PayoutRefusalException(HttpStatus.BAD_REQUEST, PayoutEligibilityResolver.UNKNOWN_PAYOUT_ACCOUNT,
                ErrorCode.UNKNOWN_PAYOUT_ACCOUNT);
    }

    private PayoutRequestedEvent toEvent(Merchant merchant, Long serviceId, Long payoutAccountId,
            CreatePayoutRequest request) {
        PayoutRequestedEvent event = new PayoutRequestedEvent();
        event.setMerchantId(merchant.getId());
        event.setMerchantServiceId(serviceId);
        event.setPayoutAccountId(payoutAccountId);
        event.setOriginReference(request.getMerchantTransactionId());
        event.setMethod(request.getMethod());
        event.setRecipientIdentifier(request.getRecipientIdentifier());
        event.setRecipientName(request.getRecipientName());
        event.setAmount(request.getAmount());
        event.setCurrency(request.getCurrency());
        event.setReference(request.getReference());
        event.setBankCode(request.getBankCode());
        event.setAccountReference(request.getAccountReference());
        event.setPayoutId(request.getPayoutId());
        event.setQuotedCustomerCharges(request.getQuotedCustomerCharges());
        event.setQuotedMerchantCharges(request.getQuotedMerchantCharges());
        event.setChannel("API");
        event.setType(request.getType() == null ? PayoutType.PAYOUT : request.getType());
        event.setApplySystemCharges(request.isSystemChargesApplied());
        event.setApplyProviderCharges(request.isProviderChargesApplied());
        return event;
    }

    private PayoutRequestResponse buildResponse(Payout payout) {
        return new PayoutRequestResponse(payout.getPublicId(), payout.getMerchantTransactionReference(), payout.getStatus());
    }

}
