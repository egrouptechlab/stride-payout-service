package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.platform.dto.MerchantServiceChargeCreateRequest;
import com.stride.payout.enums.PaidBy;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.platform.mapper.MerchantServiceChargeMapper;
import com.stride.payout.model.MerchantServiceCharge;
import com.stride.payout.repository.MerchantServiceChargeRepository;

import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MerchantServiceChargeConfigService")
class MerchantServiceChargeConfigServiceTest {
    @Mock
    private MerchantServiceChargeRepository merchantServiceChargeRepository;

    @Spy
    private MerchantServiceChargeMapper merchantServiceChargeMapper = new MerchantServiceChargeMapper();

    @InjectMocks
    private MerchantServiceChargeConfigService service;

    private static final LocalDateTime FROM = LocalDateTime.of(2026, 1, 1, 0, 0);

    private MerchantServiceChargeCreateRequest requestWith(LocalDateTime effectiveFrom, LocalDateTime effectiveTo) {
        return MerchantServiceChargeCreateRequest.builder()
                .chargeTypeId(1L)
                .feePlanId(1L)
                .paidBy(PaidBy.MERCHANT)
                .payeeRef(null)
                .effectiveFrom(effectiveFrom)
                .effectiveTo(effectiveTo)
                .build();
    }

    @Nested
    @DisplayName("Currently effective charges are queried at the injected UTC clock's time to the millisecond")
    class EffectiveCharges {
        @Test
        void effectiveQueryUsesInjectedUtcClockWithMillisecondPrecision() {
            var clock = Clock.fixed(Instant.parse("2026-11-20T08:40:00.123456Z"), ZoneOffset.UTC);
            var timedService = new MerchantServiceChargeConfigService(merchantServiceChargeRepository, clock, merchantServiceChargeMapper);
            var expected = LocalDateTime.of(2026, 11, 20, 8, 40, 0, 123_000_000);
            when(merchantServiceChargeRepository.findCurrentlyEffective(5L, expected)).thenReturn(List.of());

            assertThat(timedService.listCurrentlyEffective(5L)).isEmpty();

            verify(merchantServiceChargeRepository).findCurrentlyEffective(5L, expected);
        }
    }

    @Nested
    @DisplayName("A charge window may be open-ended but must end after it starts, and must not repeat the start of an existing window")
    class Create {
        @Test
        @DisplayName("creates a charge with an open-ended window")
        void create_openEndedWindow_succeeds() {
            when(merchantServiceChargeRepository.findByMerchantServiceIdAndChargeTypeIdAndEffectiveFrom(5L, 1L, FROM))
                    .thenReturn(Optional.empty());
            when(merchantServiceChargeRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.create(5L, requestWith(FROM, null));

            verify(merchantServiceChargeRepository).save(any(MerchantServiceCharge.class));
        }

        @Test
        @DisplayName("rejects effective_to at or before effective_from")
        void create_effectiveToNotAfterEffectiveFrom_throws() {
            assertThatThrownBy(() -> service.create(5L, requestWith(FROM, FROM)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(merchantServiceChargeRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects a duplicate (merchant_service_id, charge_type_id, effective_from)")
        void create_duplicateWindowStart_throws() {
            when(merchantServiceChargeRepository.findByMerchantServiceIdAndChargeTypeIdAndEffectiveFrom(5L, 1L, FROM))
                    .thenReturn(Optional.of(new MerchantServiceCharge()));

            assertThatThrownBy(() -> service.create(5L, requestWith(FROM, null)))
                    .isInstanceOf(DuplicateRecordException.class);

            verify(merchantServiceChargeRepository, never()).save(any());
        }
    }
}
