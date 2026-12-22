package com.stride.platform.service;

import com.stride.payout.enums.ActiveStatus;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.ProviderTariff;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanRepository;
import com.stride.payout.repository.PaymentProviderRepository;
import com.stride.payout.repository.ProviderTariffRepository;
import com.stride.platform.dto.ProviderTariffCreateRequest;
import com.stride.platform.dto.ProviderTariffDto;
import com.stride.platform.dto.ProviderTariffUpdateRequest;
import com.stride.platform.mapper.ProviderTariffMapper;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages what each payment provider charges for each kind of send. A tariff must point at a
 * {@code PROVIDER} charge type and an existing fee plan, and its window must not end before it
 * starts. Deactivating keeps the row for history.
 */
@Service
@RequiredArgsConstructor
public class ProviderTariffConfigService {

    private final ProviderTariffRepository tariffRepository;
    private final PaymentProviderRepository providerRepository;
    private final ChargeTypeRepository chargeTypeRepository;
    private final FeePlanRepository feePlanRepository;
    private final ProviderTariffMapper mapper;

    @Transactional(readOnly = true)
    public List<ProviderTariffDto> listAll() {
        return mapper.toDtoList(tariffRepository.findAll());
    }

    /**
     * @throws MissingRecordException   if the provider, charge type or fee plan does not exist
     * @throws IllegalArgumentException if the window is empty or the charge type is not a PROVIDER one
     */
    @Transactional
    public ProviderTariffDto create(ProviderTariffCreateRequest request) {
        providerRepository.findById(request.getPaymentProviderId()).orElseThrow(
                () -> new MissingRecordException("No payment provider with id " + request.getPaymentProviderId()));
        ProviderTariff tariff = new ProviderTariff();
        tariff.setPaymentProviderId(request.getPaymentProviderId());
        tariff.setPayoutType(request.getPayoutType());
        tariff.setStatus(ActiveStatus.ACTIVE);
        tariff.setStatusDescription(tariff.getStatus().description());
        apply(tariff, request.getChargeTypeId(), request.getFeePlanId(),
                request.getEffectiveFrom(), request.getEffectiveTo());
        requireNoOverlap(tariff);
        return mapper.toDto(tariffRepository.save(tariff));
    }

    @Transactional
    public ProviderTariffDto update(Long id, ProviderTariffUpdateRequest request) {
        ProviderTariff tariff = findOrThrow(id);
        apply(tariff, request.getChargeTypeId(), request.getFeePlanId(),
                request.getEffectiveFrom(), request.getEffectiveTo());
        requireNoOverlap(tariff);
        return mapper.toDto(tariffRepository.save(tariff));
    }

    @Transactional
    public ProviderTariffDto deactivate(Long id) {
        ProviderTariff tariff = findOrThrow(id);
        tariff.setStatus(ActiveStatus.INACTIVE);
        tariff.setStatusDescription(tariff.getStatus().description());
        return mapper.toDto(tariffRepository.save(tariff));
    }

    private void apply(ProviderTariff tariff, Long chargeTypeId, Long feePlanId,
            LocalDateTime effectiveFrom, LocalDateTime effectiveTo) {
        if (effectiveTo != null && !effectiveTo.isAfter(effectiveFrom)) {
            throw new IllegalArgumentException("effectiveTo must be after effectiveFrom");
        }
        ChargeType chargeType = chargeTypeRepository.findById(chargeTypeId)
                .orElseThrow(() -> new MissingRecordException("No charge type with id " + chargeTypeId));
        if (chargeType.getCategory() != ChargeCategory.PROVIDER) {
            throw new IllegalArgumentException("chargeTypeId must be a charge type of category PROVIDER");
        }
        feePlanRepository.findById(feePlanId)
                .orElseThrow(() -> new MissingRecordException("No fee plan with id " + feePlanId));
        tariff.setChargeTypeId(chargeTypeId);
        tariff.setFeePlanId(feePlanId);
        tariff.setEffectiveFrom(effectiveFrom);
        tariff.setEffectiveTo(effectiveTo);
    }

    /**
     * Two ACTIVE tariffs of one provider and send type may not share any instant, or every payout
     * through that provider would fail to price. Periods are [from, to); touching ends are fine.
     *
     * @throws DuplicateRecordException if another ACTIVE tariff overlaps this one's period
     */
    private void requireNoOverlap(ProviderTariff tariff) {
        if (tariff.getStatus() != ActiveStatus.ACTIVE) return;
        boolean overlaps = tariffRepository.findByPaymentProviderIdAndPayoutTypeAndStatus(
                tariff.getPaymentProviderId(), tariff.getPayoutType(), ActiveStatus.ACTIVE).stream()
                .filter(other -> !Objects.equals(other.getId(), tariff.getId()))
                .anyMatch(other -> startsBeforeEnd(tariff.getEffectiveFrom(), other.getEffectiveTo())
                        && startsBeforeEnd(other.getEffectiveFrom(), tariff.getEffectiveTo()));
        if (overlaps) {
            throw new DuplicateRecordException("An ACTIVE tariff for this provider and payout type already "
                    + "covers part of that period");
        }
    }

    /** True when {@code start} is before {@code end}; a null end is open-ended. */
    private boolean startsBeforeEnd(LocalDateTime start, LocalDateTime end) {
        return end == null || start.isBefore(end);
    }

    private ProviderTariff findOrThrow(Long id) {
        return tariffRepository.findById(id)
                .orElseThrow(() -> new MissingRecordException("No provider tariff with id " + id));
    }
}
