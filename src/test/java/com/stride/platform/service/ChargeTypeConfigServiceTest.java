package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.platform.dto.ChargeTypeCreateRequest;
import com.stride.payout.enums.CalculationBase;
import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.enums.PaidBy;
import com.stride.platform.mapper.ChargeTypeMapper;
import com.stride.payout.model.ChargeType;
import com.stride.payout.repository.ChargeTypeRepository;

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
@DisplayName("ChargeTypeConfigService")
class ChargeTypeConfigServiceTest {
    @Mock
    private ChargeTypeRepository chargeTypeRepository;

    @Spy
    private ChargeTypeMapper chargeTypeMapper = new ChargeTypeMapper();

    @InjectMocks
    private ChargeTypeConfigService service;

    private ChargeTypeCreateRequest requestWith(CalculationBase calculationBase, Long baseChargeTypeId,
                                                 boolean mandatory, Long defaultFeePlanId) {
        return ChargeTypeCreateRequest.builder()
                .code("PLATFORM_FEE")
                .name("Platform fee")
                .category(ChargeCategory.REVENUE)
                .ledgerAccountCode("LEDGER_PLATFORM_FEE")
                .calculationBase(calculationBase)
                .baseChargeTypeId(baseChargeTypeId)
                .mandatory(mandatory)
                .defaultFeePlanId(defaultFeePlanId)
                .defaultPaidBy(PaidBy.MERCHANT)
                .sortOrder((short) 100)
                .build();
    }

    @Nested
    @DisplayName("An AMOUNT-based charge type has no base charge type and a CHARGE-based one must name one")
    class CalculationBaseRules {
        @Test
        @DisplayName("creates an AMOUNT-based charge type with no base_charge_type_id")
        void create_amountBaseWithoutBaseChargeTypeId_succeeds() {
            when(chargeTypeRepository.findByCode("PLATFORM_FEE")).thenReturn(Optional.empty());
            when(chargeTypeRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.create(requestWith(CalculationBase.AMOUNT, null, false, null));

            verify(chargeTypeRepository).save(any(ChargeType.class));
        }

        @Test
        @DisplayName("rejects CHARGE-based with no base_charge_type_id")
        void create_chargeBaseWithoutBaseChargeTypeId_throws() {
            assertThatThrownBy(() -> service.create(requestWith(CalculationBase.CHARGE, null, false, null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(chargeTypeRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejects AMOUNT-based with a base_charge_type_id set")
        void create_amountBaseWithBaseChargeTypeId_throws() {
            assertThatThrownBy(() -> service.create(requestWith(CalculationBase.AMOUNT, 5L, false, null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(chargeTypeRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("A mandatory charge type must have a default fee plan")
    class Mandatory {
        @Test
        @DisplayName("rejects mandatory=true with no default_fee_plan_id")
        void create_mandatoryWithoutDefaultFeePlanId_throws() {
            assertThatThrownBy(() -> service.create(requestWith(CalculationBase.AMOUNT, null, true, null)))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(chargeTypeRepository, never()).save(any());
        }

        @Test
        @DisplayName("accepts mandatory=true when default_fee_plan_id is set")
        void create_mandatoryWithDefaultFeePlanId_succeeds() {
            when(chargeTypeRepository.findByCode("PLATFORM_FEE")).thenReturn(Optional.empty());
            when(chargeTypeRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.create(requestWith(CalculationBase.AMOUNT, null, true, 9L));

            verify(chargeTypeRepository).save(any(ChargeType.class));
        }
    }
}
