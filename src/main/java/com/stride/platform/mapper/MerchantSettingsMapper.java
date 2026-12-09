package com.stride.platform.mapper;

import com.stride.payout.model.Merchant;
import com.stride.platform.dto.MerchantSettingsDto;
import org.springframework.stereotype.Component;

/** Converts {@link Merchant} to the dashboard-editable {@link MerchantSettingsDto}. */
@Component
public class MerchantSettingsMapper {
    public MerchantSettingsDto toDto(Merchant merchant) {
        return MerchantSettingsDto.builder()
                .id(merchant.getId())
                .organisationId(merchant.getOrganisationId())
                .merchantCode(merchant.getMerchantCode())
                .industryMcc(merchant.getIndustryMcc())
                .system(merchant.isSystem())
                .build();
    }
}
