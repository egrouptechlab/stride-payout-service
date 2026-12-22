package com.stride.payout.service;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.MerchantServiceStatus;
import com.stride.payout.enums.PaymentProviderStatus;
import com.stride.payout.enums.PayoutAccountStatus;
import com.stride.payout.messaging.consume.PayoutRequestedEvent;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantPayoutAccount;
import com.stride.payout.model.MerchantService;
import com.stride.payout.model.PaymentProvider;
import com.stride.payout.model.PayoutAccount;
import com.stride.payout.provider.spi.PayoutRoute;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantPayoutAccountRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.payout.repository.PaymentProviderRepository;
import com.stride.payout.repository.PayoutAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Resolves a provider source that the merchant may use for this request. Checks merchant and
 * service status, source account assignment, provider status, currency, and service amount limits
 * before a payout or attempt is written. It does not check a balance; funding belongs upstream.
 */
@Service
@RequiredArgsConstructor
public class PayoutEligibilityResolver {
    static final String UNKNOWN_PAYOUT_ACCOUNT = "unknown payout account";

    private final MerchantRepository merchants;
    private final MerchantServiceRepository services;
    private final MerchantPayoutAccountRepository assignments;
    private final PayoutAccountRepository accounts;
    private final PaymentProviderRepository providers;
    private final CurrencyRepository currencies;

    /**
     * Returns a route only when the merchant, service, assignment, account, provider, currency,
     * and service amount limits permit a new payout. Existing payouts are replayed separately.
     */
    public PayoutRoute resolve(PayoutRequestedEvent event) {
        PayoutContext context = loadContext(event);
        requireActive(context);
        requireAmountAndCurrency(event, context);
        return new PayoutRoute(context.getAccount().getIdentifier(), context.getProvider().getCode(),
                context.getAccount().getAccountType());
    }

    private PayoutContext loadContext(PayoutRequestedEvent event) {
        Merchant merchant = merchants.findById(event.getMerchantId())
                .orElseThrow(() -> new IllegalArgumentException("unknown payout merchant"));
        MerchantService service = services.findById(event.getMerchantServiceId())
                .orElseThrow(() -> new IllegalArgumentException("unknown merchant service"));
        // Assignment first, one message for both: an account owned by another merchant must be
        // indistinguishable from a missing one, or the 400 detail becomes an id-existence oracle.
        MerchantPayoutAccount assignment = assignments.findByMerchantIdAndPayoutAccountId(
                event.getMerchantId(), event.getPayoutAccountId())
                .orElseThrow(() -> new IllegalArgumentException(UNKNOWN_PAYOUT_ACCOUNT));
        PayoutAccount account = accounts.findById(event.getPayoutAccountId())
                .orElseThrow(() -> new IllegalArgumentException(UNKNOWN_PAYOUT_ACCOUNT));
        PaymentProvider provider = providers.findById(account.getPaymentProviderId())
                .orElseThrow(() -> new IllegalArgumentException("unknown payment provider"));

        return new PayoutContext(merchant, service, assignment, account, provider);
    }

    private void requireActive(PayoutContext context) {
        if (!isMerchantActive(context.getMerchant())
                || !serviceBelongsToMerchant(context.getService(), context.getMerchant())
                || !areRouteSourcesActive(context)) {
            throw new IllegalArgumentException("payout route is inactive");
        }
    }

    private boolean isMerchantActive(Merchant merchant) {
        return !merchant.isDeleted() && ACTIVE_STATUS.equals(merchant.getIdentityStatus());
    }

    private boolean serviceBelongsToMerchant(MerchantService service, Merchant merchant) {
        return merchant.getId().equals(service.getMerchantId());
    }

    private boolean areRouteSourcesActive(PayoutContext context) {
        return context.getService().getStatus() == MerchantServiceStatus.ACTIVE
                && context.getAssignment().getStatus() == ActiveStatus.ACTIVE
                && context.getAccount().getStatus() == PayoutAccountStatus.ACTIVE
                && context.getProvider().getStatus() == PaymentProviderStatus.ACTIVE;
    }

    private void requireAmountAndCurrency(PayoutRequestedEvent event, PayoutContext context) {
        var currency = currencies.findById(context.getAccount().getCurrencyId())
                .orElseThrow(() -> new IllegalArgumentException("unknown payout currency"));
        if (currency.isDeleted() || !event.getCurrency().equals(currency.getCurrencyCode())
                || !withinServiceLimits(event, context.getService())) {
            throw new IllegalArgumentException("payout currency or amount is outside service limits");
        }
    }

    private boolean withinServiceLimits(PayoutRequestedEvent event, MerchantService service) {
        return event.getAmount().compareTo(service.getMinAmount()) >= 0
                && event.getAmount().compareTo(service.getMaxAmount()) <= 0;
    }

}
