package com.stride.platform.mapper;

import com.stride.payout.model.ProviderTariff;
import com.stride.platform.dto.ProviderTariffDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link ProviderTariff} to its dashboard-facing {@link ProviderTariffDto}. */
@Component
public class ProviderTariffMapper {
    public ProviderTariffDto toDto(ProviderTariff entity) {
        return ProviderTariffDto.builder()
                .id(entity.getId())
                .paymentProviderId(entity.getPaymentProviderId())
                .payoutType(entity.getPayoutType())
                .chargeTypeId(entity.getChargeTypeId())
                .feePlanId(entity.getFeePlanId())
                .effectiveFrom(entity.getEffectiveFrom())
                .effectiveTo(entity.getEffectiveTo())
                .status(entity.getStatus())
                .build();
    }

    public List<ProviderTariffDto> toDtoList(List<ProviderTariff> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
