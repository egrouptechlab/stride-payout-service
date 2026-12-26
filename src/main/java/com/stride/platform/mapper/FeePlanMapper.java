package com.stride.platform.mapper;

import com.stride.payout.model.FeePlan;
import com.stride.platform.dto.FeePlanDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link FeePlan} to its dashboard-facing {@link FeePlanDto}. */
@Component
public class FeePlanMapper {
    public FeePlanDto toDto(FeePlan entity) {
        return FeePlanDto.builder()
                .id(entity.getId())
                .code(entity.getCode())
                .name(entity.getName())
                .currencyId(entity.getCurrencyId())
                .status(entity.getStatus())
                .statusDescription(entity.getStatusDescription())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public List<FeePlanDto> toDtoList(List<FeePlan> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
