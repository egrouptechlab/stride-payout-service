package com.stride.platform.service;

import static com.stride.payout.constants.PayoutConstants.ACTIVE_STATUS;

import com.stride.platform.mapper.FeePlanMapper;
import com.stride.platform.dto.FeePlanCreateRequest;
import com.stride.platform.dto.FeePlanDto;
import com.stride.platform.dto.FeePlanUpdateRequest;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.FeePlan;
import com.stride.payout.repository.FeePlanRepository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages named, currency-specific fee plans with stable codes. Rate bands are configured
 * separately through {@link FeePlanTierConfigService}; saving a plan does not create its bands.
 */
@Service
@RequiredArgsConstructor
public class FeePlanConfigService {
    private static final String DUPLICATE_CODE_MESSAGE_TEMPLATE = "A fee plan with code %s already exists";
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No fee plan with id ";

    private final FeePlanRepository feePlanRepository;
    private final FeePlanMapper feePlanMapper;

    @Transactional(readOnly = true)
    public List<FeePlanDto> listAll() {
        return feePlanMapper.toDtoList(feePlanRepository.findAll());
    }

    @Transactional(readOnly = true)
    public FeePlanDto getById(Long id) {
        return feePlanMapper.toDto(findOrThrow(id));
    }

    /**
     * Creates an active fee plan without rate bands, retaining the supplied code as its identity.
     *
     * @throws DuplicateRecordException if another plan already uses the code
     */
    @Transactional
    public FeePlanDto create(FeePlanCreateRequest request) {
        if (feePlanRepository.findByCode(request.getCode()).isPresent()) {
            throw new DuplicateRecordException(DUPLICATE_CODE_MESSAGE_TEMPLATE.formatted(request.getCode()));
        }

        FeePlan feePlan = new FeePlan();
        feePlan.setCode(request.getCode());
        feePlan.setName(request.getName());
        feePlan.setCurrencyId(request.getCurrencyId());
        feePlan.setStatus(ACTIVE_STATUS);
        return feePlanMapper.toDto(feePlanRepository.save(feePlan));
    }

    /**
     * Replaces a plan's name, currency, and status metadata without changing its code or bands.
     *
     * @throws MissingRecordException if the plan does not exist
     */
    @Transactional
    public FeePlanDto update(Long id, FeePlanUpdateRequest request) {
        FeePlan feePlan = findOrThrow(id);
        feePlan.setName(request.getName());
        feePlan.setCurrencyId(request.getCurrencyId());
        feePlan.setStatus(request.getStatus());
        feePlan.setStatusDescription(request.getStatusDescription());
        return feePlanMapper.toDto(feePlanRepository.save(feePlan));
    }

    private FeePlan findOrThrow(Long id) {
        return feePlanRepository.findById(id)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + id));
    }
}
