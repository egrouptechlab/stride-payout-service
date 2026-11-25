package com.stride.platform.mapper;

import com.stride.payout.model.Country;
import com.stride.platform.dto.CountryConfigDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link Country} to its dashboard-facing {@link CountryConfigDto}. */
@Component
public class CountryConfigMapper {
    public CountryConfigDto toDto(Country entity) {
        return CountryConfigDto.builder()
                .id(entity.getId())
                .countryCode(entity.getCountryCode())
                .alpha3Code(entity.getAlpha3Code())
                .name(entity.getName())
                .dialCode(entity.getDialCode())
                .enabled(entity.isEnabled())
                .build();
    }

    public List<CountryConfigDto> toDtoList(List<Country> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
