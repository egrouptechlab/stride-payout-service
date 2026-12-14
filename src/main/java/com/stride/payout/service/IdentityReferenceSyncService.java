package com.stride.payout.service;

import com.stride.payout.dto.IdentityCountryReference;
import com.stride.payout.dto.IdentityCurrencyReference;
import com.stride.payout.model.Country;
import com.stride.payout.model.Currency;
import com.stride.payout.repository.CountryRepository;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.UnknownReferenceDataException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Copies Identity reference facts without changing Payout's enablement decisions. */
@Service
@RequiredArgsConstructor
public class IdentityReferenceSyncService {
    private final CurrencyRepository currencies;
    private final CountryRepository countries;

    /**
     * Upserts a currency by ID. A row created here starts {@code deleted=true}; enabling it for use
     * is a separate, local decision made through {@code /config}.
     *
     * @throws DuplicateRecordException if the code or ID is already assigned to a different one
     */
    @Transactional
    public void currency(IdentityCurrencyReference source) {
        currencies.findByCurrencyCode(source.getCurrencyCode()).ifPresent(existing -> {
            if (!existing.getId().equals(source.getId())) {
                throw new DuplicateRecordException("currency code is assigned to a different local ID");
            }
        });
        Currency currency = currencies.findById(source.getId()).orElseGet(() -> {
            Currency created = new Currency();
            created.setId(source.getId());
            created.setDeleted(true);
            return created;
        });
        if (currency.getCurrencyCode() != null && !currency.getCurrencyCode().equals(source.getCurrencyCode())) {
            throw new DuplicateRecordException("currency ID is assigned to a different code");
        }
        currency.setCurrencyCode(source.getCurrencyCode());
        currency.setNumericCode(source.getNumericCode());
        currency.setName(source.getName());
        currencies.saveAndFlush(currency);
    }

    /**
     * Upserts a country by ID. A row created here starts {@code enabled=false}; enabling it for use
     * is a separate, local decision made through {@code /config}. The country's currency must
     * already have been synced.
     *
     * @throws DuplicateRecordException if the code or ID is already assigned to a different one
     * @throws UnknownReferenceDataException if the referenced currency hasn't been synced yet
     */
    @Transactional
    public void country(IdentityCountryReference source) {
        countries.findByCountryCode(source.getCountryCode()).ifPresent(existing -> {
            if (!existing.getId().equals(source.getId())) {
                throw new DuplicateRecordException("country code is assigned to a different local ID");
            }
        });
        Currency currency = currencies.findByCurrencyCode(source.getCurrencyCode())
                .orElseThrow(() -> new UnknownReferenceDataException("country currency must be synchronized first"));
        Country country = countries.findById(source.getId()).orElseGet(() -> {
            Country created = new Country();
            created.setId(source.getId());
            created.setEnabled(false);
            return created;
        });
        if (country.getCountryCode() != null && !country.getCountryCode().equals(source.getCountryCode())) {
            throw new DuplicateRecordException("country ID is assigned to a different code");
        }
        country.setCountryCode(source.getCountryCode());
        country.setAlpha3Code(source.getAlpha3Code());
        country.setNumericCode(source.getNumericCode());
        country.setName(source.getName());
        country.setCurrencyId(currency.getId());
        country.setDialCode(source.getDialCode());
        country.setNationalNumberLength(source.getNationalNumberLength());
        countries.saveAndFlush(country);
    }
}
