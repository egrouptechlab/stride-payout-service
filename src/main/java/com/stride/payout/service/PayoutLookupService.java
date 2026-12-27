package com.stride.payout.service;

import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.MerchantServiceResponse;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.dto.PayoutFilterDto;
import com.stride.payout.dto.PayoutLookupNames;
import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.model.Currency;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.PaymentProvider;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PaymentProviderRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import com.stride.payout.repository.PayoutAttemptRepository;
import com.stride.payout.repository.PayoutChargeRepository;
import com.stride.payout.repository.PayoutRepository;
import com.stride.payout.repository.ProviderPayoutCallbackRepository;
import com.stride.shared.dto.PageResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only merchant-facing payout lookups. Ownership is always the caller's own merchant,
 * resolved from claims the same way {@link PayoutRequestService#create} does - never accepted
 * from a filter or path value. A payout belonging to a different merchant is indistinguishable
 * from a missing one.
 */
@Service
@RequiredArgsConstructor
public class PayoutLookupService {
    private final MerchantRepository merchants;
    private final PayoutRepository payouts;
    private final PayoutAttemptRepository attemptRepository;
    private final PayoutChargeRepository chargeRepository;
    private final MerchantPayoutAccountRepository assignmentRepository;
    private final PayoutAccountRepository payoutAccountRepository;
    private final CurrencyRepository currencyRepository;
    private final PaymentProviderRepository paymentProviderRepository;
    private final ProviderPayoutCallbackRepository callbackRepository;
    private final MerchantServiceRepository merchantServiceRepository;

    /** The caller's own payout services, for the portal's "Initiate payout" service-code picker. */
    public List<MerchantServiceResponse> listServices(Long organisationId) {
        Merchant merchant = resolveMerchant(organisationId);
        return merchantServiceRepository.findByMerchantIdOrderByServiceCodeAsc(merchant.getId()).stream()
                .map(service -> new MerchantServiceResponse(service.getServiceCode(), service.getMinAmount(),
                        service.getMaxAmount(), service.getStatus().name()))
                .toList();
    }

    /**
     * Looks up a public payout ID under the merchant resolved from the organisation claim. A
     * missing row or a payout owned by another merchant produces the same not-found response.
     */
    public PayoutSummaryResponse getPayout(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return summaryMapper(List.of(payout)).apply(payout);
    }

    /**
     * Reads a payout by public ID for Finance's system caller (its token, no merchant headers), only
     * when the payout belongs to the system merchant: Finance asks this before releasing the hold of
     * a refund or reversal whose re-forward was refused. A payout that was never saved is 404, which
     * Finance reads as "safe to release". Another merchant's payout stays 403, as before, so it is
     * never mistaken for a missing one; so is every read when no system merchant is configured.
     */
    public PayoutSummaryResponse getSystemPayout(UUID payoutId) {
        Merchant systemMerchant = merchants.findBySystemTrue()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "system merchant not configured"));
        Payout payout = payouts.findByPublicId(payoutId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
        if (!systemMerchant.getId().equals(payout.getMerchantId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant organisation claim required");
        }
        return summaryMapper(List.of(payout)).apply(payout);
    }

    /**
     * Lists the merchant's own payouts against the given filter/pagination criteria. A date-only
     * bound is converted to a start/end-of-day {@code LocalDateTime} before it can compare
     * against {@code submittedAt}/{@code completedAt}: a {@code *To} date includes the whole of
     * that day, via an exclusive upper bound one day later.
     */
    public PageResponse<PayoutSummaryResponse> listPayouts(Long organisationId, PayoutFilterDto filters) {
        Merchant merchant = resolveMerchant(organisationId);
        LocalDateTime submittedFrom = startOfDay(filters.getSubmittedFrom());
        LocalDateTime submittedTo = endOfDayExclusive(filters.getSubmittedTo());
        LocalDateTime completedFrom = startOfDay(filters.getCompletedFrom());
        LocalDateTime completedTo = endOfDayExclusive(filters.getCompletedTo());
        Page<Payout> page = payouts.findWithFilters(merchant.getId(), filters, submittedFrom, submittedTo,
                completedFrom, completedTo, PageRequest.of(filters.getPage(), filters.getSize()));
        return PageResponse.of(page, summaryMapper(page.getContent()));
    }

    private LocalDateTime startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    private LocalDateTime endOfDayExclusive(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay();
    }

    /**
     * Lists every provider submission for a payout, oldest first. A payout the dispatch worker
     * has not yet picked up has none; this returns an empty list, not an error.
     */
    public List<PayoutAttemptResponse> listAttempts(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return attemptRepository.findAttemptResponsesByPayoutId(payout.getId());
    }

    /**
     * Lists every charge line applied to a payout at creation time, with each charge type's code
     * and name joined in.
     */
    public List<PayoutChargeResponse> listCharges(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return chargeRepository.findChargeResponsesByPayoutId(payout.getId());
    }

    /**
     * Lists the merchant's assigned payout sources, joined with each source's account, currency
     * and provider. The account/currency/provider catalogs are batch-loaded by the distinct IDs
     * on the merchant's assignments rather than queried per assignment.
     */
    public List<MerchantPayoutAccountResponse> listAccounts(Long organisationId) {
        return accountsOf(resolveMerchant(organisationId));
    }

    /**
     * The same accounts for ops, chosen by the merchant's own ID rather than the caller's
     * organisation claim; 404 if no such merchant exists.
     */
    public List<MerchantPayoutAccountResponse> listAccountsByMerchantId(Long merchantId) {
        return accountsOf(merchants.findById(merchantId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "merchant not found")));
    }

    /**
     * The system merchant's payout sources, which Finance's platform payments are sent from. 404 when no
     * merchant is flagged as the system merchant, as for an unknown merchant.
     */
    public List<MerchantPayoutAccountResponse> listSystemAccounts() {
        return accountsOf(merchants.findBySystemTrue()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "system merchant not found")));
    }

    private List<MerchantPayoutAccountResponse> accountsOf(Merchant merchant) {
        List<MerchantPayoutAccount> assignments = assignmentRepository.findByMerchantId(merchant.getId());
        List<Long> accountIds = assignments.stream().map(MerchantPayoutAccount::getPayoutAccountId).distinct().toList();
        Map<Long, PayoutAccount> accountsById = payoutAccountRepository.findAllById(accountIds).stream()
                .collect(Collectors.toMap(PayoutAccount::getId, Function.identity()));
        List<Short> currencyIds = accountsById.values().stream().map(PayoutAccount::getCurrencyId).distinct().toList();
        Map<Short, Currency> currenciesById = currencyRepository.findAllById(currencyIds).stream()
                .collect(Collectors.toMap(Currency::getId, Function.identity()));
        List<Long> providerIds = accountsById.values().stream().map(PayoutAccount::getPaymentProviderId).distinct().toList();
        Map<Long, PaymentProvider> providersById = paymentProviderRepository.findAllById(providerIds).stream()
                .collect(Collectors.toMap(PaymentProvider::getId, Function.identity()));
        return assignments.stream()
                .map(assignment -> buildAccountResponse(assignment, accountsById, currenciesById, providersById))
                .toList();
    }

    private MerchantPayoutAccountResponse buildAccountResponse(MerchantPayoutAccount assignment,
            Map<Long, PayoutAccount> accountsById, Map<Short, Currency> currenciesById,
            Map<Long, PaymentProvider> providersById) {
        PayoutAccount account = accountsById.get(assignment.getPayoutAccountId());
        Currency currency = currenciesById.get(account.getCurrencyId());
        PaymentProvider provider = providersById.get(account.getPaymentProviderId());
        return new MerchantPayoutAccountResponse(account.getId(), account.getAccountType(), account.getIdentifier(),
                account.getName(), currency.getCurrencyCode(), provider.getCode(), provider.getName(),
                account.getStatus().name(), assignment.getStatus().name());
    }

    /**
     * Resolves the merchant from the organisation claim and loads the payout, throwing the same
     * 404 whether the payout is missing or owned by a different merchant. Shared by every
     * merchant-facing per-payout read (attempts, charges, callbacks) so each gets one ownership
     * check, not a duplicated one.
     */
    Payout ownedPayout(Long organisationId, UUID payoutId) {
        Merchant merchant = resolveMerchant(organisationId);
        return payouts.findByPublicIdAndMerchantId(payoutId, merchant.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
    }

    private Merchant resolveMerchant(Long organisationId) {
        return merchants.findByOrganisationId(organisationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant not found"));
    }

    /**
     * Maps report rows with the merchant, service, payout account and provider names, read in one
     * joined query for the whole page rather than per row.
     */
    private Function<Payout, PayoutSummaryResponse> summaryMapper(List<Payout> rows) {
        Map<Long, PayoutLookupNames> names = lookupNamesById(rows);
        // Null-safe: an immutable map rejects a null key, and an unsaved row has no id.
        return payout -> buildSummary(payout, payout.getId() == null ? null : names.get(payout.getId()));
    }

    /** One joined read for every row's names; a row with no id (never persisted) gets none. */
    private Map<Long, PayoutLookupNames> lookupNamesById(List<Payout> rows) {
        List<Long> ids = rows.stream().map(Payout::getId).filter(Objects::nonNull).toList();
        return ids.isEmpty()
                ? Map.of()
                : payouts.findLookupNamesByIds(ids).stream()
                        .collect(Collectors.toMap(PayoutLookupNames::getPayoutId, Function.identity()));
    }

    private PayoutSummaryResponse buildSummary(Payout payout, PayoutLookupNames names) {
        return new PayoutSummaryResponse(payout.getPublicId(), payout.getMerchantTransactionReference(),
                payout.getStatus(), payout.getStatusDescription(), payout.getDestinationType(),
                payout.getDestinationAccount(), payout.getRecipientName(), payout.getVerifiedName(),
                names == null ? null : names.getPayoutAccountIdentifier(),
                names == null ? null : names.getServiceCode(),
                names == null ? null : names.getPayoutAccountName(),
                names == null ? null : names.getProviderName(),
                names == null ? null : names.getMerchantTradingName(),
                names == null ? null : names.getMerchantCode(),
                payout.getAmount(), payout.getCurrency(), payout.getCustomerCharges(), payout.getMerchantCharges(),
                payout.getCreatedAt(), payout.getSubmittedAt(), payout.getCompletedAt());
    }

    /**
     * Lists every provider callback received for a payout, in the order received.
     */
    public List<PayoutCallbackResponse> listCallbacks(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return callbackRepository.findByPayoutIdOrderByIdAsc(payout.getId()).stream()
                .map(this::buildCallbackResponse)
                .toList();
    }

    private PayoutCallbackResponse buildCallbackResponse(ProviderPayoutCallback callback) {
        return new PayoutCallbackResponse(callback.getMessageType(), callback.getProviderRequestId(),
                callback.getProviderTransactionId(), callback.getResultCode(), callback.getDecision(),
                callback.getReasonCode(), callback.getCreatedAt());
    }
}
