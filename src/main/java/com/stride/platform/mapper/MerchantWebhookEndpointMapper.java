package com.stride.platform.mapper;

import com.stride.payout.model.MerchantWebhookEndpoint;
import com.stride.platform.dto.MerchantWebhookEndpointDto;
import java.util.List;
import org.springframework.stereotype.Component;

/** Converts {@link MerchantWebhookEndpoint} to its dashboard-facing {@link MerchantWebhookEndpointDto}. */
@Component
public class MerchantWebhookEndpointMapper {
    public MerchantWebhookEndpointDto toDto(MerchantWebhookEndpoint entity) {
        return MerchantWebhookEndpointDto.builder()
                .id(entity.getId())
                .merchantId(entity.getMerchantId())
                .eventGroup(entity.getEventGroup())
                .url(entity.getUrl())
                .signingSecretRef(entity.getSigningSecretRef())
                .status(entity.getStatus())
                .build();
    }

    public List<MerchantWebhookEndpointDto> toDtoList(List<MerchantWebhookEndpoint> entities) {
        return entities.stream().map(this::toDto).toList();
    }
}
