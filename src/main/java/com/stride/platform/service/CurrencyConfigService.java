package com.stride.platform.service;

import com.stride.platform.mapper.CurrencyConfigMapper;
import com.stride.platform.dto.CurrencyConfigDto;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.Currency;
import com.stride.payout.repository.CurrencyRepository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Controls the soft-deletion flag of seeded currencies without changing their reference fields.
 * Currency availability uses {@code is_deleted}; there is no separate enabled flag.
 */
@Service
@RequiredArgsConstructor
public class CurrencyConfigService {
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No currency with id ";

    private final CurrencyRepository currencyRepository;
    private final CurrencyConfigMapper currencyConfigMapper;

    @Transactional(readOnly = true)
    public List<CurrencyConfigDto> listAll() {
        return currencyConfigMapper.toDtoList(currencyRepository.findAll());
    }

    @Transactional(readOnly = true)
    public CurrencyConfigDto getById(Short id) {
        return currencyConfigMapper.toDto(findOrThrow(id));
    }

    /**
     * Marks or restores a currency through soft deletion; no currency row is physically removed.
     *
     * @throws MissingRecordException if the currency does not exist
     */
    @Transactional
    public CurrencyConfigDto setDeleted(Short id, boolean deleted) {
        Currency currency = findOrThrow(id);
        currency.setDeleted(deleted);
        return currencyConfigMapper.toDto(currencyRepository.save(currency));
    }

    private Currency findOrThrow(Short id) {
        return currencyRepository.findById(id)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + id));
    }
}
