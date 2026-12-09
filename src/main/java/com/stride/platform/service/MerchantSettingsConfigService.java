package com.stride.platform.service;

import com.stride.platform.mapper.MerchantSettingsMapper;
import com.stride.platform.dto.MerchantSettingsDto;
import com.stride.platform.dto.MerchantSettingsUpdateRequest;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.Merchant;
import com.stride.payout.repository.MerchantRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Updates Payout-owned merchant code, industry MCC and system flag without changing identity-owned fields.
 */
@Service
@RequiredArgsConstructor
public class MerchantSettingsConfigService {
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No merchant with id ";

    private final MerchantRepository merchantRepository;
    private final MerchantSettingsMapper merchantSettingsMapper;

    /**
     * Replaces the merchant code and industry MCC on an existing identity-synchronized merchant, and sets the
     * system flag when the request carries one. Organisation identity and other identity-owned fields remain
     * unchanged.
     *
     * @throws MissingRecordException   if the merchant does not exist
     * @throws DuplicateRecordException if another merchant is already the system merchant: unflag it first
     */
    @Transactional
    public MerchantSettingsDto updateSettings(Long merchantId, MerchantSettingsUpdateRequest request) {
        Merchant merchant = merchantRepository.findById(merchantId)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + merchantId));
        merchant.setMerchantCode(request.getMerchantCode());
        merchant.setIndustryMcc(request.getIndustryMcc());
        if (request.getSystem() != null) {
            if (request.getSystem()) {
                requireNoOtherSystemMerchant(merchantId);
            }
            merchant.setSystem(request.getSystem());
        }
        Merchant saved = merchantRepository.save(merchant);
        return merchantSettingsMapper.toDto(saved);
    }

    /** The unique index allows one system merchant; say which one holds it rather than fail on the index. */
    private void requireNoOtherSystemMerchant(Long merchantId) {
        merchantRepository.findBySystemTrue()
                .filter(current -> !current.getId().equals(merchantId))
                .ifPresent(current -> {
                    throw new DuplicateRecordException("Merchant " + current.getId()
                            + " is already the system merchant; set system to false on it first");
                });
    }
}
