package com.stride.platform.service;

import com.stride.platform.mapper.MerchantSettingsMapper;
import com.stride.platform.dto.MerchantSettingsDto;
import com.stride.platform.dto.MerchantSettingsUpdateRequest;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.Merchant;
import com.stride.payout.repository.MerchantRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Updates Payout-owned merchant code and industry MCC without changing identity-owned fields.
 */
@Service
@RequiredArgsConstructor
public class MerchantSettingsConfigService {
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No merchant with id ";

    private final MerchantRepository merchantRepository;
    private final MerchantSettingsMapper merchantSettingsMapper;

    /**
     * Replaces the merchant code and industry MCC on an existing identity-synchronized merchant.
     * Organisation identity and other identity-owned fields remain unchanged.
     *
     * @throws MissingRecordException if the merchant does not exist
     */
    @Transactional
    public MerchantSettingsDto updateSettings(Long merchantId, MerchantSettingsUpdateRequest request) {
        Merchant merchant = merchantRepository.findById(merchantId)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + merchantId));
        merchant.setMerchantCode(request.getMerchantCode());
        merchant.setIndustryMcc(request.getIndustryMcc());
        Merchant saved = merchantRepository.save(merchant);
        return merchantSettingsMapper.toDto(saved);
    }
}
