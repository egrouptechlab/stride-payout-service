package com.stride.payout.service;

import com.stride.payout.dto.MerchantIdentitySyncRequest;
import com.stride.payout.model.Country;
import com.stride.payout.model.Merchant;
import com.stride.payout.repository.CountryRepository;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantRepository;
import com.stride.shared.exception.UnknownReferenceDataException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Upserts identity-owned merchant fields without emitting an event.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MerchantSyncService {
    private static final String UNKNOWN_REFERENCE_MESSAGE_TEMPLATE = "Unknown or disabled %s '%s' for organisation %s";
    private static final String COUNTRY_REFERENCE_KIND = "country";
    private static final String CURRENCY_REFERENCE_KIND = "currency";

    private final MerchantRepository merchantRepository;
    private final CountryRepository countryRepository;
    private final CurrencyRepository currencyRepository;

    /**
     * Upserts a merchant by organisation ID after resolving its enabled country and known currency.
     * Payout-owned settings are preserved and no downstream event is raised. Repeated requests
     * update the same row.
     *
     * @throws UnknownReferenceDataException if the country is unavailable or currency is unknown
     */
    @Transactional
    public void sync(Long organisationId, MerchantIdentitySyncRequest request) {
        Country country = resolveCountry(organisationId, request);
        requireKnownCurrency(organisationId, request);
        saveMerchant(organisationId, request, country);
    }

    private Country resolveCountry(Long organisationId, MerchantIdentitySyncRequest request) {
        return countryRepository
                .findByCountryCodeAndEnabledTrueAndDeletedFalse(request.getCountryCode())
                .orElseThrow(() -> unknownReferenceData(COUNTRY_REFERENCE_KIND, request.getCountryCode(), organisationId));
    }

    private void requireKnownCurrency(Long organisationId, MerchantIdentitySyncRequest request) {
        if (!currencyRepository.existsByCurrencyCodeAndDeletedFalse(request.getCurrencyCode())) {
            throw unknownReferenceData(CURRENCY_REFERENCE_KIND, request.getCurrencyCode(), organisationId);
        }
    }

    private void saveMerchant(Long organisationId, MerchantIdentitySyncRequest request, Country country) {
        Merchant merchant = merchantRepository.findByOrganisationId(organisationId)
                .orElseGet(Merchant::new);
        merchant.setOrganisationId(organisationId);
        merchant.setTradingName(request.getTradingName());
        merchant.setEmail(request.getEmail());
        merchant.setCountryId(country.getId());
        merchant.setIdentityStatus(request.getIdentityStatus());
        merchantRepository.save(merchant);
        log.info("[MerchantSync][Saved] Merchant details updated from Identity; only ACTIVE merchants can "
                + "pay out. organisationId={}, identityStatus={}",
                organisationId, request.getIdentityStatus());
    }

    private UnknownReferenceDataException unknownReferenceData(String kind, String code, Long organisationId) {
        log.error("[MerchantSync][Rejected] Merchant update not applied: unknown or disabled reference data. "
                + "Enable it in /config, then retry the request. "
                + "organisationId={}, kind={}, code={}",
                organisationId, kind, code);
        return new UnknownReferenceDataException(
                UNKNOWN_REFERENCE_MESSAGE_TEMPLATE.formatted(kind, code, organisationId));
    }
}
