package com.stride.payout.service;

import com.stride.payout.exception.UnknownReferenceDataException;
import com.stride.payout.messaging.consume.MerchantFeatureChangedEvent;
import com.stride.payout.messaging.consume.MerchantPayload;
import com.stride.payout.model.Country;
import com.stride.payout.model.Merchant;
import com.stride.payout.repository.CountryRepository;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Upserts identity-owned merchant fields without emitting an event. There is no event-version
 * guard: delivery order is last-write-wins, so an older redelivery can overwrite newer values.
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
     * Payout-owned settings are preserved and no downstream event is raised.
     *
     * <p>Repeated payloads are safe to apply, but there is no version check: the last message
     * received wins, even when it represents older identity data.</p>
     *
     * @throws UnknownReferenceDataException if the country is unavailable or currency is unknown
     */
    @Transactional
    public void sync(MerchantFeatureChangedEvent event) {
        MerchantPayload payload = event.getMerchant();
        Country country = resolveCountry(payload);
        requireKnownCurrency(payload);
        saveMerchant(payload, country);
    }

    private Country resolveCountry(MerchantPayload payload) {
        return countryRepository
                .findByCountryCodeAndEnabledTrueAndDeletedFalse(payload.getCountryCode())
                .orElseThrow(() -> unknownReferenceData(COUNTRY_REFERENCE_KIND, payload.getCountryCode(), payload.getOrganisationId()));
    }

    private void requireKnownCurrency(MerchantPayload payload) {
        if (!currencyRepository.existsByCurrencyCodeAndDeletedFalse(payload.getCurrencyCode())) {
            throw unknownReferenceData(CURRENCY_REFERENCE_KIND, payload.getCurrencyCode(), payload.getOrganisationId());
        }
    }

    private void saveMerchant(MerchantPayload payload, Country country) {
        Merchant merchant = merchantRepository.findByOrganisationId(payload.getOrganisationId())
                .orElseGet(Merchant::new);
        merchant.setOrganisationId(payload.getOrganisationId());
        merchant.setTradingName(payload.getTradingName());
        merchant.setEmail(payload.getEmail());
        merchant.setCountryId(country.getId());
        merchant.setIdentityStatus(payload.getIdentityStatus());
        merchantRepository.save(merchant);
        log.info("[MerchantSync][Saved] Merchant details updated from Identity; only ACTIVE merchants can "
                + "pay out. organisationId={}, identityStatus={}",
                payload.getOrganisationId(), payload.getIdentityStatus());
    }

    private UnknownReferenceDataException unknownReferenceData(String kind, String code, Long organisationId) {
        log.error("[MerchantSync][Rejected] Merchant update not applied and will be dead-lettered: unknown or "
                + "disabled reference data. Enable it in /v1/config, then replay the message. "
                + "organisationId={}, kind={}, code={}",
                organisationId, kind, code);
        return new UnknownReferenceDataException(
                UNKNOWN_REFERENCE_MESSAGE_TEMPLATE.formatted(kind, code, organisationId));
    }
}
