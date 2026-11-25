package com.stride.platform.service;

import com.stride.platform.mapper.MerchantServiceChargeMapper;
import com.stride.platform.dto.MerchantServiceChargeCreateRequest;
import com.stride.platform.dto.MerchantServiceChargeDto;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.payout.model.MerchantServiceCharge;
import com.stride.payout.repository.MerchantServiceChargeRepository;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates effective-dated service charges; changes use new rows rather than updates.
 * Listing returns only currently effective rows, not history.
 */
@Service
@RequiredArgsConstructor
public class MerchantServiceChargeConfigService {
    private static final String DUPLICATE_CHARGE_MESSAGE_PREFIX =
            "A charge for this merchant service/charge type already starts at ";
    private static final String INVALID_EFFECTIVE_RANGE_MESSAGE = "effective_to must be after effective_from";

    private final MerchantServiceChargeRepository merchantServiceChargeRepository;
    private final Clock clock;
    private final MerchantServiceChargeMapper merchantServiceChargeMapper;

    /**
     * Returns assignments whose effective interval contains the current application-local time.
     * Historical and future assignments are excluded.
     */
    @Transactional(readOnly = true)
    public List<MerchantServiceChargeDto> listCurrentlyEffective(Long merchantServiceId) {
        var effective = merchantServiceChargeRepository.findCurrentlyEffective(
                merchantServiceId, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS));
        return merchantServiceChargeMapper.toDtoList(effective);
    }

    /**
     * Adds an effective-dated service charge without rewriting an existing assignment.
     * The duplicate check covers the same service, charge type, and start time, not interval overlap.
     *
     * @throws IllegalArgumentException if the end time is not after the start time
     * @throws DuplicateRecordException if an assignment with the same start key exists
     */
    @Transactional
    public MerchantServiceChargeDto create(Long merchantServiceId, MerchantServiceChargeCreateRequest request) {
        validateEffectiveRange(request);
        requireNoDuplicate(merchantServiceId, request);
        MerchantServiceCharge charge = merchantServiceChargeMapper.toEntity(merchantServiceId, request);
        return merchantServiceChargeMapper.toDto(merchantServiceChargeRepository.save(charge));
    }

    private void validateEffectiveRange(MerchantServiceChargeCreateRequest request) {
        if (request.getEffectiveTo() != null && !request.getEffectiveTo().isAfter(request.getEffectiveFrom())) {
            throw new IllegalArgumentException(INVALID_EFFECTIVE_RANGE_MESSAGE);
        }
    }

    private void requireNoDuplicate(Long merchantServiceId, MerchantServiceChargeCreateRequest request) {
        boolean duplicate = merchantServiceChargeRepository
                .findByMerchantServiceIdAndChargeTypeIdAndEffectiveFrom(
                        merchantServiceId, request.getChargeTypeId(), request.getEffectiveFrom())
                .isPresent();
        if (duplicate) {
            throw new DuplicateRecordException(
                    DUPLICATE_CHARGE_MESSAGE_PREFIX + request.getEffectiveFrom());
        }
    }
}
