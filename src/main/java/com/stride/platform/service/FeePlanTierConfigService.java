package com.stride.platform.service;

import java.util.function.Predicate;
import com.stride.platform.mapper.FeePlanTierMapper;
import com.stride.platform.dto.FeePlanTierDto;
import com.stride.platform.dto.FeePlanTierRequest;
import com.stride.shared.exception.MissingRecordException;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.repository.FeePlanTierRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Configures fee-plan bands, validating whole-unit money, range ordering and fee caps
 * in addition to DTO field constraints.
 */
@Service
@RequiredArgsConstructor
public class FeePlanTierConfigService {
    private static final BigDecimal MAX_FEE_PERCENT = BigDecimal.valueOf(100);
    private static final String FIXED_FEE_FIELD = "fixed_fee";
    private static final String INVALID_AMOUNT_RANGE_MESSAGE = "max_amount must be >= min_amount";
    private static final String INVALID_FEE_RANGE_MESSAGE = "max_fee must be >= min_fee";
    private static final String INVALID_PERCENT_MESSAGE = "fee_percent must be between 0 and 100";
    private static final String MAX_AMOUNT_FIELD = "max_amount";
    private static final String MAX_FEE_FIELD = "max_fee";
    private static final String MIN_AMOUNT_FIELD = "min_amount";
    private static final String MIN_FEE_FIELD = "min_fee";
    private static final String NON_NEGATIVE_MESSAGE_SUFFIX = " must not be negative";
    private static final String NOT_FOUND_MESSAGE_PREFIX = "No fee plan tier with id ";
    private static final String WHOLE_NUMBER_MESSAGE_SUFFIX = " must be a whole number";

    private final FeePlanTierRepository feePlanTierRepository;
    private final FeePlanTierMapper feePlanTierMapper;

    @Transactional(readOnly = true)
    public List<FeePlanTierDto> listByFeePlan(Long feePlanId) {
        return feePlanTierMapper.toDtoList(feePlanTierRepository.findByFeePlanId(feePlanId));
    }

    /**
     * Adds a fee band to the supplied plan after checking whole-unit amounts, ordered ranges,
     * and percentage bounds. Tier intervals are inclusive and cannot overlap.
     *
     * @throws IllegalArgumentException if a range, amount, or percentage rule is violated
     */
    @Transactional
    public FeePlanTierDto create(Long feePlanId, FeePlanTierRequest request) {
        validate(request);
        requireNoOverlappingTier(feePlanId, existing -> true, request);

        FeePlanTier tier = new FeePlanTier();
        tier.setFeePlanId(feePlanId);
        applyRequest(tier, request);
        return feePlanTierMapper.toDto(feePlanTierRepository.save(tier));
    }

    /**
     * Replaces a band's calculation settings while keeping its existing fee-plan association.
     *
     * @throws IllegalArgumentException if a range, amount, or percentage rule is violated
     * @throws MissingRecordException if the tier does not exist
     */
    @Transactional
    public FeePlanTierDto update(Long tierId, FeePlanTierRequest request) {
        validate(request);

        FeePlanTier tier = feePlanTierRepository.findById(tierId)
                .orElseThrow(() -> new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + tierId));
        requireNoOverlappingTier(tier.getFeePlanId(), existing -> !Objects.equals(existing.getId(), tierId), request);
        applyRequest(tier, request);
        return feePlanTierMapper.toDto(feePlanTierRepository.save(tier));
    }

    /**
     * Physically deletes the identified fee band rather than marking it inactive.
     *
     * @throws MissingRecordException if the tier does not exist
     */
    @Transactional
    public void delete(Long tierId) {
        if (!feePlanTierRepository.existsById(tierId)) {
            throw new MissingRecordException(NOT_FOUND_MESSAGE_PREFIX + tierId);
        }
        feePlanTierRepository.deleteById(tierId);
    }

    private void applyRequest(FeePlanTier tier, FeePlanTierRequest request) {
        tier.setFeeType(request.getFeeType());
        tier.setMinAmount(request.getMinAmount());
        tier.setMaxAmount(request.getMaxAmount());
        tier.setFixedFee(request.getFixedFee());
        tier.setFeePercent(request.getFeePercent());
        tier.setMinFee(request.getMinFee());
        tier.setMaxFee(request.getMaxFee());
    }

    private void requireNoOverlappingTier(Long feePlanId, Predicate<FeePlanTier> comparable,
                                          FeePlanTierRequest request) {
        boolean overlaps = feePlanTierRepository.findByFeePlanId(feePlanId).stream()
                .filter(comparable)
                .anyMatch(existing -> overlaps(existing, request));
        if (overlaps) {
            throw new IllegalArgumentException("fee plan tiers must not overlap");
        }
    }

    private boolean overlaps(FeePlanTier existing, FeePlanTierRequest request) {
        return (existing.getMaxAmount() == null || existing.getMaxAmount().compareTo(request.getMinAmount()) >= 0)
                && (request.getMaxAmount() == null || request.getMaxAmount().compareTo(existing.getMinAmount()) >= 0);
    }

    private void validate(FeePlanTierRequest request) {
        if (request.getMaxAmount() != null && request.getMaxAmount().compareTo(request.getMinAmount()) < 0) {
            throw new IllegalArgumentException(INVALID_AMOUNT_RANGE_MESSAGE);
        }
        if (request.getMaxFee() != null && request.getMaxFee().compareTo(request.getMinFee()) < 0) {
            throw new IllegalArgumentException(INVALID_FEE_RANGE_MESSAGE);
        }
        if (request.getFeePercent().compareTo(BigDecimal.ZERO) < 0
                || request.getFeePercent().compareTo(MAX_FEE_PERCENT) > 0) {
            throw new IllegalArgumentException(INVALID_PERCENT_MESSAGE);
        }
        requireWholeAndNonNegative(MIN_AMOUNT_FIELD, request.getMinAmount(), true);
        requireWholeAndNonNegative(MAX_AMOUNT_FIELD, request.getMaxAmount(), false);
        requireWholeAndNonNegative(FIXED_FEE_FIELD, request.getFixedFee(), true);
        requireWholeAndNonNegative(MIN_FEE_FIELD, request.getMinFee(), true);
        requireWholeAndNonNegative(MAX_FEE_FIELD, request.getMaxFee(), false);
    }

    private void requireWholeAndNonNegative(String fieldName, BigDecimal value, boolean nonNegativeRequired) {
        if (value == null) {
            return;
        }
        if (value.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException(fieldName + WHOLE_NUMBER_MESSAGE_SUFFIX);
        }
        if (nonNegativeRequired && value.signum() < 0) {
            throw new IllegalArgumentException(fieldName + NON_NEGATIVE_MESSAGE_SUFFIX);
        }
    }
}
