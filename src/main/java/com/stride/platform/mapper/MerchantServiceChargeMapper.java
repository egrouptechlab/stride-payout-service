package com.stride.platform.mapper;

import com.stride.payout.model.MerchantServiceCharge;
import com.stride.platform.dto.MerchantServiceChargeCreateRequest;
import com.stride.platform.dto.MerchantServiceChargeDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link MerchantServiceCharge} to its dashboard-facing {@link MerchantServiceChargeDto}. */
@Component
public class MerchantServiceChargeMapper {
    public MerchantServiceChargeDto toDto(MerchantServiceCharge entity) {
        return MerchantServiceChargeDto.builder()
                .id(entity.getId())
                .merchantServiceId(entity.getMerchantServiceId())
                .chargeTypeId(entity.getChargeTypeId())
                .feePlanId(entity.getFeePlanId())
                .paidBy(entity.getPaidBy())
                .payeeRef(entity.getPayeeRef())
                .effectiveFrom(entity.getEffectiveFrom())
                .effectiveTo(entity.getEffectiveTo())
                .build();
    }

    public List<MerchantServiceChargeDto> toDtoList(List<MerchantServiceCharge> entities) {
        return entities.stream().map(this::toDto).toList();
    }

    public MerchantServiceCharge toEntity(Long merchantServiceId, MerchantServiceChargeCreateRequest request) {
        MerchantServiceCharge charge = new MerchantServiceCharge();
        charge.setMerchantServiceId(merchantServiceId);
        charge.setChargeTypeId(request.getChargeTypeId());
        charge.setFeePlanId(request.getFeePlanId());
        charge.setPaidBy(request.getPaidBy());
        charge.setPayeeRef(request.getPayeeRef());
        charge.setEffectiveFrom(request.getEffectiveFrom());
        charge.setEffectiveTo(request.getEffectiveTo());
        return charge;
    }
}
