package com.stride.platform.mapper;

import com.stride.payout.model.Currency;
import com.stride.platform.dto.CurrencyConfigDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link Currency} to its dashboard-facing {@link CurrencyConfigDto}. */
@Component
public class CurrencyConfigMapper {
    public CurrencyConfigDto toDto(Currency entity) {
        return CurrencyConfigDto.builder()
                .id(entity.getId())
                .currencyCode(entity.getCurrencyCode())
                .name(entity.getName())
                .deleted(entity.isDeleted())
                .build();
    }

    public List<CurrencyConfigDto> toDtoList(List<Currency> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
