package com.stride.platform.mapper;

import com.stride.payout.model.ChargeType;
import com.stride.platform.dto.ChargeTypeDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link ChargeType} to its dashboard-facing {@link ChargeTypeDto}. */
@Component
public class ChargeTypeMapper {
    public ChargeTypeDto toDto(ChargeType entity) {
        return ChargeTypeDto.builder()
                .id(entity.getId())
                .code(entity.getCode())
                .name(entity.getName())
                .category(entity.getCategory())
                .ledgerAccountCode(entity.getLedgerAccountCode())
                .calculationBase(entity.getCalculationBase())
                .baseChargeTypeId(entity.getBaseChargeTypeId())
                .mandatory(entity.isMandatory())
                .defaultFeePlanId(entity.getDefaultFeePlanId())
                .defaultPaidBy(entity.getDefaultPaidBy())
                .sortOrder(entity.getSortOrder())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public List<ChargeTypeDto> toDtoList(List<ChargeType> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
