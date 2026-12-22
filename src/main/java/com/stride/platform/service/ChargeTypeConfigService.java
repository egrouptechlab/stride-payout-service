package com.stride.platform.service;

import com.stride.payout.enums.ActiveStatus;
import com.stride.platform.mapper.ChargeTypeMapper;
import com.stride.platform.dto.ChargeTypeCreateRequest;
import com.stride.platform.dto.ChargeTypeDto;
import com.stride.platform.dto.ChargeTypeSettings;
import com.stride.platform.dto.ChargeTypeUpdateRequest;
import com.stride.payout.enums.CalculationBase;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.ChargeType;
import com.stride.payout.repository.ChargeTypeRepository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Configures the charge catalog, enforcing base-charge dependencies and mandatory fee-plan
 * defaults in addition to DTO field constraints.
 */
@Service
@RequiredArgsConstructor
public class ChargeTypeConfigService {
    private static final String DUPLICATE_CODE_MESSAGE_TEMPLATE = "A charge type with code %s already exists";
    private static final String DEFAULT_FEE_PLAN_REQUIRED_MESSAGE = "default_fee_plan_id is required when mandatory is true";
    private static final String INVALID_BASE_CHARGE_MESSAGE = "base_charge_type_id is required when calculation_base is CHARGE, and forbidden otherwise";
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No charge type with id ";

    private final ChargeTypeRepository chargeTypeRepository;
    private final ChargeTypeMapper chargeTypeMapper;

    @Transactional(readOnly = true)
    public List<ChargeTypeDto> listAll() {
        return chargeTypeMapper.toDtoList(chargeTypeRepository.findAll());
    }

    @Transactional(readOnly = true)
    public ChargeTypeDto getById(Long id) {
        return chargeTypeMapper.toDto(findOrThrow(id));
    }

    /**
     * Creates an active charge definition with a stable unique code after validating its base-charge
     * and mandatory-default configuration. Request field validation must occur before this call.
     *
     * @throws IllegalArgumentException if base-charge or mandatory fee-plan settings are inconsistent
     * @throws DuplicateRecordException if the code is already registered
     */
    @Transactional
    public ChargeTypeDto create(ChargeTypeCreateRequest request) {
        validateBaseChargeTypeConsistency(request.getCalculationBase(), request.getBaseChargeTypeId());
        validateMandatoryConsistency(request.isMandatory(), request.getDefaultFeePlanId());

        if (chargeTypeRepository.findByCode(request.getCode()).isPresent()) {
            throw new DuplicateRecordException(DUPLICATE_CODE_MESSAGE_TEMPLATE.formatted(request.getCode()));
        }

        ChargeType chargeType = new ChargeType();
        chargeType.setCode(request.getCode());
        chargeType.setStatus(ActiveStatus.ACTIVE);
        chargeType.setStatusDescription(chargeType.getStatus().description());
        applyRequest(chargeType, request);

        return chargeTypeMapper.toDto(chargeTypeRepository.save(chargeType));
    }

    /**
     * Replaces the mutable catalog settings while preserving the charge's code. This changes future
     * calculations, not ledger destinations already copied into historical charge snapshots.
     *
     * @throws IllegalArgumentException if base-charge or mandatory fee-plan settings are inconsistent
     * @throws MissingRecordException if the charge type does not exist
     */
    @Transactional
    public ChargeTypeDto update(Long id, ChargeTypeUpdateRequest request) {
        validateBaseChargeTypeConsistency(request.getCalculationBase(), request.getBaseChargeTypeId());
        validateMandatoryConsistency(request.isMandatory(), request.getDefaultFeePlanId());

        ChargeType chargeType = findOrThrow(id);
        chargeType.setStatus(request.getStatus());
        chargeType.setStatusDescription(chargeType.getStatus().description());
        applyRequest(chargeType, request);

        return chargeTypeMapper.toDto(chargeTypeRepository.save(chargeType));
    }

    private void applyRequest(ChargeType chargeType, ChargeTypeSettings request) {
        chargeType.setName(request.getName());
        chargeType.setCategory(request.getCategory());
        chargeType.setLedgerAccountCode(request.getLedgerAccountCode());
        chargeType.setCalculationBase(request.getCalculationBase());
        chargeType.setBaseChargeTypeId(request.getBaseChargeTypeId());
        chargeType.setMandatory(request.isMandatory());
        chargeType.setDefaultFeePlanId(request.getDefaultFeePlanId());
        chargeType.setDefaultPaidBy(request.getDefaultPaidBy());
        chargeType.setSortOrder(request.getSortOrder());
    }

    private void validateBaseChargeTypeConsistency(CalculationBase calculationBase, Long baseChargeTypeId) {
        boolean consistent = (calculationBase == CalculationBase.AMOUNT) == (baseChargeTypeId == null);
        if (!consistent) {
            throw new IllegalArgumentException(
                    INVALID_BASE_CHARGE_MESSAGE);
        }
    }

    private void validateMandatoryConsistency(boolean mandatory, Long defaultFeePlanId) {
        if (mandatory && defaultFeePlanId == null) {
            throw new IllegalArgumentException(DEFAULT_FEE_PLAN_REQUIRED_MESSAGE);
        }
    }

    private ChargeType findOrThrow(Long id) {
        return chargeTypeRepository.findById(id)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + id));
    }
}
