package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.FeeType;
import com.stride.platform.dto.FeePlanTierRequest;
import com.stride.platform.mapper.FeePlanTierMapper;
import com.stride.payout.model.FeePlanTier;
import com.stride.payout.repository.FeePlanTierRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("FeePlanTierConfigService")
class FeePlanTierConfigServiceTest {
    @Mock
    private FeePlanTierRepository feePlanTierRepository;

    @Spy
    private FeePlanTierMapper feePlanTierMapper = new FeePlanTierMapper();

    @InjectMocks
    private FeePlanTierConfigService service;

    private FeePlanTierRequest requestWith(BigDecimal minAmount, BigDecimal maxAmount, BigDecimal fixedFee,
                                            BigDecimal feePercent, BigDecimal minFee, BigDecimal maxFee) {
        return requestWith(FeeType.FLAT_BANDS, minAmount, maxAmount, fixedFee, feePercent, minFee, maxFee);
    }

    private FeePlanTierRequest requestWith(FeeType feeType, BigDecimal minAmount, BigDecimal maxAmount,
                                            BigDecimal fixedFee, BigDecimal feePercent, BigDecimal minFee,
                                            BigDecimal maxFee) {
        return FeePlanTierRequest.builder()
                .feeType(feeType)
                .minAmount(minAmount)
                .maxAmount(maxAmount)
                .fixedFee(fixedFee)
                .feePercent(feePercent)
                .minFee(minFee)
                .maxFee(maxFee)
                .build();
    }

    @Nested
    @DisplayName("A whole-money tier in a sensible range is saved with its chosen fee type")
    class ValidTiers {
        @Test
        @DisplayName("creates a valid whole-money tier within a sensible range")
        void create_validTier_succeeds() {
            when(feePlanTierRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.create(1L, requestWith(new BigDecimal("0"), new BigDecimal("1000"), new BigDecimal("10"),
                    new BigDecimal("1.5"), new BigDecimal("5"), new BigDecimal("50")));

            verify(feePlanTierRepository).save(any(FeePlanTier.class));
        }

        @Test
        @DisplayName("persists and returns the selected rate type for a tier")
        void create_percentageTier_persistsFeeType() {
            when(feePlanTierRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            FeePlanTierRequest request = requestWith(FeeType.PERCENT, BigDecimal.ZERO, null, BigDecimal.ZERO,
                    BigDecimal.ONE, BigDecimal.ZERO, null);

            var response = service.create(1L, request);

            ArgumentCaptor<FeePlanTier> tierCaptor = ArgumentCaptor.forClass(FeePlanTier.class);
            verify(feePlanTierRepository).save(tierCaptor.capture());
            assertThat(tierCaptor.getValue().getFeeType()).isEqualTo(FeeType.PERCENT);
            assertThat(response.getFeeType()).isEqualTo(FeeType.PERCENT);
        }
    }

    @Nested
    @DisplayName("A tier may not overlap another tier's inclusive band, though an update ignores the tier itself")
    class Overlap {
        @Test
        void rejectsOverlappingInclusiveBands() {
            FeePlanTier existing = new FeePlanTier();
            existing.setMinAmount(BigDecimal.ZERO);
            existing.setMaxAmount(new BigDecimal("100"));
            when(feePlanTierRepository.findByFeePlanId(1L)).thenReturn(List.of(existing));

            assertThatThrownBy(() -> service.create(1L, requestWith(new BigDecimal("100"), null, BigDecimal.ONE,
                    BigDecimal.ZERO, BigDecimal.ZERO, null)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("overlap");
            verify(feePlanTierRepository, never()).save(any());
        }

        @Test
        void updatingTierIgnoresItselfButRejectsAnotherOverlappingTier() {
            FeePlanTier current = new FeePlanTier();
            current.setId(5L);
            current.setFeePlanId(1L);
            current.setMinAmount(BigDecimal.ZERO);
            current.setMaxAmount(new BigDecimal("99"));
            FeePlanTier other = new FeePlanTier();
            other.setId(6L);
            other.setFeePlanId(1L);
            other.setMinAmount(new BigDecimal("100"));
            when(feePlanTierRepository.findById(5L)).thenReturn(Optional.of(current));
            when(feePlanTierRepository.findByFeePlanId(1L)).thenReturn(List.of(current, other));
            when(feePlanTierRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.update(5L, requestWith(BigDecimal.ZERO, new BigDecimal("99"), BigDecimal.ONE,
                    BigDecimal.ZERO, BigDecimal.ZERO, null));
            assertThatThrownBy(() -> service.update(5L, requestWith(BigDecimal.ZERO, new BigDecimal("100"),
                    BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, null)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("overlap");
        }
    }

    @Nested
    @DisplayName("Inverted amount or fee bounds, a percentage over 100, a fractional amount or a negative fee are refused and nothing is saved")
    class InvalidBounds {
        @Test
        @DisplayName("rejects max_amount below min_amount")
        void create_maxAmountBelowMinAmount_throws() {
            assertThatThrownBy(() -> service.create(1L, requestWith(new BigDecimal("100"), new BigDecimal("50"),
                    new BigDecimal("10"), new BigDecimal("1"), new BigDecimal("5"), null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(feePlanTierRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects max_fee below min_fee")
        void create_maxFeeBelowMinFee_throws() {
            assertThatThrownBy(() -> service.create(1L, requestWith(new BigDecimal("0"), new BigDecimal("1000"),
                    new BigDecimal("10"), new BigDecimal("1"), new BigDecimal("50"), new BigDecimal("10"))))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(feePlanTierRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects a fee_percent over 100")
        void create_feePercentOver100_throws() {
            assertThatThrownBy(() -> service.create(1L, requestWith(new BigDecimal("0"), new BigDecimal("1000"),
                    new BigDecimal("10"), new BigDecimal("150"), new BigDecimal("5"), null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(feePlanTierRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects a fractional min_amount")
        void create_fractionalMinAmount_throws() {
            assertThatThrownBy(() -> service.create(1L, requestWith(new BigDecimal("10.50"), new BigDecimal("1000"),
                    new BigDecimal("10"), new BigDecimal("1"), new BigDecimal("5"), null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(feePlanTierRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects a negative fixed_fee")
        void create_negativeFixedFee_throws() {
            assertThatThrownBy(() -> service.create(1L, requestWith(new BigDecimal("0"), new BigDecimal("1000"),
                    new BigDecimal("-10"), new BigDecimal("1"), new BigDecimal("5"), null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(feePlanTierRepository, never()).save(any());
        }
    }
}
