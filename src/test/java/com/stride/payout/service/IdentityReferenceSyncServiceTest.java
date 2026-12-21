package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.IdentityCountryReference;
import com.stride.payout.dto.IdentityCurrencyReference;
import com.stride.payout.model.Country;
import com.stride.payout.model.Currency;
import com.stride.payout.repository.CountryRepository;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.shared.exception.DuplicateRecordException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IdentityReferenceSyncServiceTest {
    @Mock
    CurrencyRepository currencies;
    @Mock
    CountryRepository countries;

    @Test
    void newCurrencyIsUnavailableAndExistingCountryRemainsEnabled() {
        IdentityReferenceSyncService service = new IdentityReferenceSyncService(currencies, countries);
        when(currencies.findByCurrencyCode("KES")).thenReturn(Optional.empty());
        when(currencies.findById((short) 1)).thenReturn(Optional.empty());
        service.currency(currencyReference((short) 1, "KES", "404", "Kenyan shilling"));
        ArgumentCaptor<Currency> newCurrency = ArgumentCaptor.forClass(Currency.class);
        verify(currencies).saveAndFlush(newCurrency.capture());
        assertThat(newCurrency.getValue().isDeleted()).isTrue();

        Country existing = new Country();
        existing.setId((short) 1);
        existing.setCountryCode("KE");
        existing.setEnabled(true);
        when(currencies.findByCurrencyCode("KES")).thenReturn(Optional.of(newCurrency.getValue()));
        when(countries.findByCountryCode("KE")).thenReturn(Optional.of(existing));
        when(countries.findById((short) 1)).thenReturn(Optional.of(existing));
        service.country(countryReference((short) 1, "KE", "KEN", "404", "Kenya", "KES", "254", (byte) 9));
        assertThat(existing.isEnabled()).isTrue();
    }

    @Test
    void mismatchedCurrencyIdFailsClosed() {
        IdentityReferenceSyncService service = new IdentityReferenceSyncService(currencies, countries);
        Currency existing = new Currency();
        existing.setId((short) 2);
        existing.setCurrencyCode("KES");
        when(currencies.findByCurrencyCode("KES")).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.currency(currencyReference((short) 1, "KES", "404", "Kenyan shilling")))
                .isInstanceOf(DuplicateRecordException.class);
    }

    private static IdentityCurrencyReference currencyReference(Short id, String currencyCode, String numericCode, String name) {
        IdentityCurrencyReference reference = new IdentityCurrencyReference();
        reference.setId(id);
        reference.setCurrencyCode(currencyCode);
        reference.setNumericCode(numericCode);
        reference.setName(name);
        return reference;
    }

    private static IdentityCountryReference countryReference(Short id, String countryCode, String alpha3Code,
            String numericCode, String name, String currencyCode, String dialCode, Byte nationalNumberLength) {
        IdentityCountryReference reference = new IdentityCountryReference();
        reference.setId(id);
        reference.setCountryCode(countryCode);
        reference.setAlpha3Code(alpha3Code);
        reference.setNumericCode(numericCode);
        reference.setName(name);
        reference.setCurrencyCode(currencyCode);
        reference.setDialCode(dialCode);
        reference.setNationalNumberLength(nationalNumberLength);
        return reference;
    }
}
