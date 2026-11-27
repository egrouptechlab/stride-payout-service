package com.stride.payout.service;

import com.stride.payout.dto.MerchantPayoutAccountResponse;
import com.stride.payout.dto.PayoutAttemptResponse;
import com.stride.payout.dto.PayoutCallbackResponse;
import com.stride.payout.dto.PayoutChargeResponse;
import com.stride.payout.dto.PayoutFilterDto;
import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.Currency;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.PaymentProvider;
import com.stride.payout.model.Payout;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.model.PayoutAttempt;
import com.stride.payout.model.PayoutCharge;
import com.stride.payout.model.ProviderPayoutCallback;
import com.stride.payout.repository.ChargeTypeRepository;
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
import java.util.stream.Stream;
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
    private final ChargeTypeRepository chargeTypeRepository;

    /**
     * Looks up a public payout ID under the merchant resolved from the organisation claim. A
     * missing row or a payout owned by another merchant produces the same not-found response.
     */
    public PayoutSummaryResponse get(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return summaryMapper(List.of(payout)).apply(payout);
    }

    /**
     * Lists the merchant's own payouts against the given filter/pagination criteria. A date-only
     * bound is converted to a start/end-of-day {@code LocalDateTime} before it can compare
     * against {@code submittedAt}/{@code completedAt}: a {@code *To} date includes the whole of
     * that day, via an exclusive upper bound one day later.
     */
    public PageResponse<PayoutSummaryResponse> list(Long organisationId, PayoutFilterDto filters) {
        Merchant merchant = merchant(organisationId);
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
    public List<PayoutAttemptResponse> attempts(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return attemptRepository.findByPayoutIdOrderByAttemptNumberAsc(payout.getId()).stream()
                .map(this::attemptResponse)
                .toList();
    }

    private PayoutAttemptResponse attemptResponse(PayoutAttempt attempt) {
        return new PayoutAttemptResponse(attempt.getAttemptNumber(), attempt.getProviderCode(), attempt.getState(),
                attempt.getResponseCode(), attempt.getResponseDescription(), attempt.getStartedAt(),
                attempt.getRespondedAt(), attempt.getTryCount());
    }

    /**
     * Lists every charge line applied to a payout at creation time.
     */
    public List<PayoutChargeResponse> charges(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        List<PayoutCharge> charges = chargeRepository.findByPayoutIdOrderByIdAsc(payout.getId());
        Map<Long, String> codes = lookup(charges.stream().map(PayoutCharge::getChargeTypeId),
                chargeTypeRepository::findAllById, ChargeType::getId, ChargeType::getCode);
        return charges.stream()
                .map(charge -> chargeResponse(charge, nameFor(codes, charge.getChargeTypeId())))
                .toList();
    }

    private PayoutChargeResponse chargeResponse(PayoutCharge charge, String chargeTypeCode) {
        return new PayoutChargeResponse(chargeTypeCode, charge.getBaseAmount(), charge.getAmount(),
                charge.getPaidBy(), charge.getLedgerAccountCode());
    }

    /**
     * Lists the merchant's assigned payout sources, joined with each source's account, currency
     * and provider. The account/currency/provider catalogs are batch-loaded by the distinct IDs
     * on the merchant's assignments rather than queried per assignment.
     */
    public List<MerchantPayoutAccountResponse> accounts(Long organisationId) {
        Merchant merchant = merchant(organisationId);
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
                .map(assignment -> accountResponse(assignment, accountsById, currenciesById, providersById))
                .toList();
    }

    private MerchantPayoutAccountResponse accountResponse(MerchantPayoutAccount assignment,
            Map<Long, PayoutAccount> accountsById, Map<Short, Currency> currenciesById,
            Map<Long, PaymentProvider> providersById) {
        PayoutAccount account = accountsById.get(assignment.getPayoutAccountId());
        Currency currency = currenciesById.get(account.getCurrencyId());
        PaymentProvider provider = providersById.get(account.getPaymentProviderId());
        return new MerchantPayoutAccountResponse(account.getAccountType(), account.getIdentifier(),
                account.getName(), currency.getCurrencyCode(), provider.getCode(), provider.getName(),
                account.getStatus(), assignment.getStatus());
    }

    /**
     * Resolves the merchant from the organisation claim and loads the payout, throwing the same
     * 404 whether the payout is missing or owned by a different merchant. Shared by every
     * merchant-facing per-payout read (attempts, charges, callbacks) so each gets one ownership
     * check, not a duplicated one.
     */
    Payout ownedPayout(Long organisationId, UUID payoutId) {
        Merchant merchant = merchant(organisationId);
        return payouts.findByPublicIdAndMerchantId(payoutId, merchant.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "payout not found"));
    }

    private Merchant merchant(Long organisationId) {
        return merchants.findByOrganisationId(organisationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant not found"));
    }

    /**
     * Maps report rows with the merchant-facing names of their payout account and service
     * (identifier, service code), batch-loaded once for the whole page rather than per row.
     */
    private Function<Payout, PayoutSummaryResponse> summaryMapper(List<Payout> rows) {
        Map<Long, String> identifiers = lookup(rows.stream().map(Payout::getPayoutAccountId),
                payoutAccountRepository::findAllById, PayoutAccount::getId, PayoutAccount::getIdentifier);
        Map<Long, String> serviceCodes = lookup(rows.stream().map(Payout::getMerchantServiceId),
                merchantServiceRepository::findAllById, MerchantService::getId, MerchantService::getServiceCode);
        return payout -> summary(payout, nameFor(identifiers, payout.getPayoutAccountId()),
                nameFor(serviceCodes, payout.getMerchantServiceId()));
    }

    /** Null-safe: a row may carry no id, and immutable maps reject a null key. */
    private static String nameFor(Map<Long, String> names, Long id) {
        return id == null ? null : names.get(id);
    }

    private static <T> Map<Long, String> lookup(Stream<Long> ids, Function<List<Long>, List<T>> loader,
            Function<T, Long> idOf, Function<T, String> nameOf) {
        List<Long> distinct = ids.filter(Objects::nonNull).distinct().toList();
        return distinct.isEmpty() ? Map.of()
                : loader.apply(distinct).stream().collect(Collectors.toMap(idOf, nameOf));
    }

    private PayoutSummaryResponse summary(Payout payout, String payoutAccountIdentifier, String serviceCode) {
        return new PayoutSummaryResponse(payout.getPublicId(), payout.getMerchantTransactionReference(),
                payout.getStatus(), payout.getStatusDescription(), payout.getDestinationType(),
                payout.getDestinationAccount(), payoutAccountIdentifier, serviceCode,
                payout.getAmount(), payout.getCurrency(), payout.getCustomerCharges(), payout.getMerchantCharges(),
                payout.getSubmittedAt(), payout.getCompletedAt());
    }

    /**
     * Lists every provider callback received for a payout, in the order received.
     */
    public List<PayoutCallbackResponse> callbacks(Long organisationId, UUID payoutId) {
        Payout payout = ownedPayout(organisationId, payoutId);
        return callbackRepository.findByPayoutIdOrderByIdAsc(payout.getId()).stream()
                .map(this::callbackResponse)
                .toList();
    }

    private PayoutCallbackResponse callbackResponse(ProviderPayoutCallback callback) {
        return new PayoutCallbackResponse(callback.getMessageType(), callback.getProviderRequestId(),
                callback.getProviderTransactionId(), callback.getResultCode(), callback.getDecision(),
                callback.getReasonCode(), callback.getCreatedAt());
    }
}
