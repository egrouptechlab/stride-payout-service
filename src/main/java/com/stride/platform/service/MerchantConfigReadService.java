package com.stride.platform.service;

import com.stride.payout.model.MerchantService;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.platform.dto.MerchantConfigDto;
import com.stride.platform.dto.MerchantFilterDto;
import com.stride.platform.dto.MerchantServiceConfigDto;
import com.stride.platform.repository.MerchantConfigRepository;
import com.stride.shared.dto.PageResponse;
import com.stride.shared.exception.MissingRecordException;

import java.util.List;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dashboard reads of every merchant (admin, not scoped to a caller's organisation) and of each
 * merchant's payout services. Merchant and service writes stay where they are: identity's sync and
 * the merchant-settings PATCH.
 */
@Service
@RequiredArgsConstructor
public class MerchantConfigReadService {
    private static final String MERCHANT_NOT_FOUND_PREFIX = "No merchant with id ";
    private static final String SERVICE_NOT_FOUND_TEMPLATE = "No service with id %d for merchant %d";

    private final MerchantRepository merchantRepository;
    private final MerchantServiceRepository merchantServiceRepository;
    private final MerchantConfigRepository merchantConfigRepository;

    /** Pages every non-deleted merchant matching the filters; blank text filters are ignored. */
    @Transactional(readOnly = true)
    public PageResponse<MerchantConfigDto> listMerchants(MerchantFilterDto filters) {
        return PageResponse.of(merchantConfigRepository.findViews(
                blankToNull(filters.getSearch()), blankToNull(filters.getMerchantCode()), filters.getOrganisationId(),
                blankToNull(filters.getIdentityStatus()), filters.getCountryId(),
                PageRequest.of(filters.getPage(), filters.getSize())), Function.identity());
    }

    /**
     * One merchant by id, including a soft-deleted one so an admin can still see it.
     *
     * @throws MissingRecordException if the merchant does not exist
     */
    @Transactional(readOnly = true)
    public MerchantConfigDto getMerchant(Long merchantId) {
        return merchantConfigRepository.findViewById(merchantId)
                .orElseThrow(() -> new MissingRecordException(MERCHANT_NOT_FOUND_PREFIX + merchantId));
    }

    /**
     * Every payout service of a live merchant, any status, by service code.
     *
     * @throws MissingRecordException if the merchant does not exist or is soft-deleted
     */
    @Transactional(readOnly = true)
    public List<MerchantServiceConfigDto> listServices(Long merchantId) {
        merchantRepository.findById(merchantId)
                .filter(merchant -> !merchant.isDeleted())
                .orElseThrow(() -> new MissingRecordException(MERCHANT_NOT_FOUND_PREFIX + merchantId));
        return merchantServiceRepository.findByMerchantIdOrderByServiceCodeAsc(merchantId).stream()
                .map(MerchantConfigReadService::toDto)
                .toList();
    }

    /**
     * One of the merchant's services.
     *
     * @throws MissingRecordException if the service doesn't exist or belongs to another merchant
     */
    @Transactional(readOnly = true)
    public MerchantServiceConfigDto getService(Long merchantId, Long serviceId) {
        return merchantServiceRepository.findByIdAndMerchantId(serviceId, merchantId)
                .map(MerchantConfigReadService::toDto)
                .orElseThrow(() -> new MissingRecordException(SERVICE_NOT_FOUND_TEMPLATE.formatted(serviceId, merchantId)));
    }

    private static MerchantServiceConfigDto toDto(MerchantService service) {
        return MerchantServiceConfigDto.builder()
                .id(service.getId())
                .merchantId(service.getMerchantId())
                .serviceCode(service.getServiceCode())
                .minAmount(service.getMinAmount())
                .maxAmount(service.getMaxAmount())
                .dailyLimit(service.getDailyLimit())
                .approvalThreshold(service.getApprovalThreshold())
                .status(service.getStatus())
                .statusDescription(service.getStatusDescription())
                .createdAt(service.getCreatedAt())
                .updatedAt(service.getUpdatedAt())
                .build();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
