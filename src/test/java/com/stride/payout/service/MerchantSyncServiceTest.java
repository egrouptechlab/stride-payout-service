package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.exception.UnknownReferenceDataException;
import com.stride.payout.messaging.consume.MerchantFeatureChangedEvent;
import com.stride.payout.messaging.consume.MerchantPayload;
import com.stride.payout.model.Country;
import com.stride.payout.model.Merchant;
import com.stride.payout.repository.CountryRepository;
import com.stride.payout.repository.CurrencyRepository;
import com.stride.payout.repository.MerchantRepository;

import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MerchantSyncService")
class MerchantSyncServiceTest {
    @Mock
    private MerchantRepository merchantRepository;

    @Mock
    private CountryRepository countryRepository;

    @Mock
    private CurrencyRepository currencyRepository;

    private MerchantSyncService service;

    private MerchantFeatureChangedEvent eventFor(long organisationId) {
        MerchantPayload payload = MerchantPayload.builder()
                .organisationId(organisationId)
                .legalName("Acme Ltd")
                .tradingName("Acme")
                .email("acme@example.com")
                .phoneNumber("+254700000000")
                .countryCode("KE")
                .currencyCode("KES")
                .identityStatus("ACTIVE")
                .build();
        return MerchantFeatureChangedEvent.builder()
                .version(42L)
                .merchant(payload)
                .build();
    }

    private Country kenya() {
        Country country = new Country();
        country.setId((short) 1);
        country.setCountryCode("KE");
        country.setAlpha3Code("KEN");
        country.setName("Kenya");
        country.setDialCode("254");
        country.setNationalNumberLength((byte) 9);
        country.setCurrencyId((short) 1);
        country.setEnabled(true);
        return country;
    }

    @Nested
    @DisplayName("Syncing a merchant creates it on first sight and afterwards updates the same row by organisation ID")
    class Upsert {
        @Test
        @DisplayName("creates a new merchant when none exists for the organisation yet")
        void sync_noExistingMerchant_createsOne() {
            service = new MerchantSyncService(merchantRepository, countryRepository, currencyRepository);
            when(countryRepository.findByCountryCodeAndEnabledTrueAndDeletedFalse("KE"))
                    .thenReturn(Optional.of(kenya()));
            when(currencyRepository.existsByCurrencyCodeAndDeletedFalse("KES")).thenReturn(true);
            when(merchantRepository.findByOrganisationId(99L)).thenReturn(Optional.empty());

            service.sync(eventFor(99L));

            ArgumentCaptor<Merchant> captor = ArgumentCaptor.forClass(Merchant.class);
            verify(merchantRepository).save(captor.capture());
            Merchant saved = captor.getValue();
            assertThat(saved.getOrganisationId()).isEqualTo(99L);
            assertThat(saved.getTradingName()).isEqualTo("Acme");
            assertThat(saved.getEmail()).isEqualTo("acme@example.com");
            assertThat(saved.getCountryId()).isEqualTo((short) 1);
            assertThat(saved.getIdentityStatus()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("updates the existing merchant row by organisation_id, never inserts a second one")
        void sync_existingMerchant_updatesInPlace() {
            service = new MerchantSyncService(merchantRepository, countryRepository, currencyRepository);
            when(countryRepository.findByCountryCodeAndEnabledTrueAndDeletedFalse("KE"))
                    .thenReturn(Optional.of(kenya()));
            when(currencyRepository.existsByCurrencyCodeAndDeletedFalse("KES")).thenReturn(true);
            Merchant existing = new Merchant();
            existing.setId(7L);
            existing.setOrganisationId(99L);
            existing.setTradingName("Old Name");
            when(merchantRepository.findByOrganisationId(99L)).thenReturn(Optional.of(existing));

            service.sync(eventFor(99L));

            ArgumentCaptor<Merchant> captor = ArgumentCaptor.forClass(Merchant.class);
            verify(merchantRepository).save(captor.capture());
            assertThat(captor.getValue().getId()).isEqualTo(7L);
            assertThat(captor.getValue().getTradingName()).isEqualTo("Acme");
        }
    }

    @Nested
    @DisplayName("An unknown country or currency is rejected before the merchant is read or saved")
    class ReferenceData {
        @Test
        @DisplayName("an unknown or disabled country is rejected before touching merchant at all")
        void sync_unknownCountry_throwsAndNeverTouchesMerchant() {
            service = new MerchantSyncService(merchantRepository, countryRepository, currencyRepository);
            when(countryRepository.findByCountryCodeAndEnabledTrueAndDeletedFalse("KE"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.sync(eventFor(99L)))
                    .isInstanceOf(UnknownReferenceDataException.class);

            verify(merchantRepository, never()).findByOrganisationId(any());
            verify(merchantRepository, never()).save(any());
        }

        @Test
        @DisplayName("an unknown or deleted currency is rejected before touching merchant at all")
        void sync_unknownCurrency_throwsAndNeverTouchesMerchant() {
            service = new MerchantSyncService(merchantRepository, countryRepository, currencyRepository);
            when(countryRepository.findByCountryCodeAndEnabledTrueAndDeletedFalse("KE"))
                    .thenReturn(Optional.of(kenya()));
            when(currencyRepository.existsByCurrencyCodeAndDeletedFalse("KES")).thenReturn(false);

            assertThatThrownBy(() -> service.sync(eventFor(99L)))
                    .isInstanceOf(UnknownReferenceDataException.class);

            verify(merchantRepository, never()).findByOrganisationId(any());
            verify(merchantRepository, never()).save(any());
        }
    }
}
