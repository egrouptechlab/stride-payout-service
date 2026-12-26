package com.stride.platform.mapper;

import com.stride.payout.model.FeePlanTier;
import com.stride.platform.dto.FeePlanTierDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link FeePlanTier} to its dashboard-facing {@link FeePlanTierDto}. */
@Component
public class FeePlanTierMapper {
    public FeePlanTierDto toDto(FeePlanTier entity) {
        return FeePlanTierDto.builder()
                .id(entity.getId())
                .feePlanId(entity.getFeePlanId())
                .feeType(entity.getFeeType())
                .minAmount(entity.getMinAmount())
                .maxAmount(entity.getMaxAmount())
                .fixedFee(entity.getFixedFee())
                .feePercent(entity.getFeePercent())
                .minFee(entity.getMinFee())
                .maxFee(entity.getMaxFee())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public List<FeePlanTierDto> toDtoList(List<FeePlanTier> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
