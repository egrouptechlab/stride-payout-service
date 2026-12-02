package com.stride.platform.service;

import com.stride.platform.mapper.CountryConfigMapper;
import com.stride.platform.dto.CountryConfigDto;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.Country;
import com.stride.payout.repository.CountryRepository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Controls payout availability for seeded countries. Only {@code is_enabled} is writable;
 * country creation and reference-data changes are outside this service.
 */
@Service
@RequiredArgsConstructor
public class CountryConfigService {
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No country with id ";

    private final CountryRepository countryRepository;
    private final CountryConfigMapper countryConfigMapper;

    @Transactional(readOnly = true)
    public List<CountryConfigDto> listAll() {
        return countryConfigMapper.toDtoList(countryRepository.findAll());
    }

    @Transactional(readOnly = true)
    public CountryConfigDto getById(Short id) {
        return countryConfigMapper.toDto(findOrThrow(id));
    }

    /**
     * Changes only the country's payout-availability flag, preserving seeded reference fields.
     *
     * @throws MissingRecordException if the country does not exist
     */
    @Transactional
    public CountryConfigDto setEnabled(Short id, boolean enabled) {
        Country country = findOrThrow(id);
        country.setEnabled(enabled);
        return countryConfigMapper.toDto(countryRepository.save(country));
    }

    private Country findOrThrow(Short id) {
        return countryRepository.findById(id)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + id));
    }
}
