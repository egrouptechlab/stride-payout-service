package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.FeePlanStatus;
import com.stride.payout.model.FeePlan;
import com.stride.payout.repository.FeePlanRepository;
import com.stride.platform.dto.FeePlanCreateRequest;
import com.stride.platform.dto.FeePlanUpdateRequest;
import com.stride.platform.mapper.FeePlanMapper;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.MissingRecordException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Fee plan codes are unique and never change once created: a second plan with an existing code is
 * refused before anything is saved, and an update changes everything except the code.
 */
class FeePlanConfigServiceTest {
    private final FeePlanRepository feePlanRepository = mock(FeePlanRepository.class);
    private final FeePlanConfigService service = new FeePlanConfigService(feePlanRepository, new FeePlanMapper());

    @BeforeEach
    void saveReturnsWhatItWasGiven() {
        when(feePlanRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static FeePlan existingPlan() {
        FeePlan plan = new FeePlan();
        plan.setId(4L);
        plan.setCode("STANDARD");
        plan.setName("Standard");
        plan.setCurrencyId((short) 1);
        plan.applyStatus(FeePlanStatus.ACTIVE);
        return plan;
    }

    @Nested
    @DisplayName("Creating a fee plan saves a new code as ACTIVE and refuses a code that already exists")
    class Create {
        @Test
        void aNewCodeIsSavedAsActive() {
            when(feePlanRepository.findByCode("STANDARD")).thenReturn(Optional.empty());

            service.create(FeePlanCreateRequest.builder().code("STANDARD").name("Standard").currencyId((short) 1).build());

            ArgumentCaptor<FeePlan> saved = ArgumentCaptor.forClass(FeePlan.class);
            verify(feePlanRepository).save(saved.capture());
            assertThat(saved.getValue().getCode()).isEqualTo("STANDARD");
            assertThat(saved.getValue().getStatus()).isEqualTo(FeePlanStatus.ACTIVE);
            assertThat(saved.getValue().getStatusDescription()).isEqualTo(FeePlanStatus.ACTIVE.description());
        }

        @Test
        void anExistingCodeIsADuplicateAndNothingIsSaved() {
            when(feePlanRepository.findByCode("STANDARD")).thenReturn(Optional.of(existingPlan()));

            assertThatThrownBy(() -> service.create(
                    FeePlanCreateRequest.builder().code("STANDARD").name("Copy").currencyId((short) 1).build()))
                    .isInstanceOf(DuplicateRecordException.class).hasMessageContaining("STANDARD");
            verify(feePlanRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("Updating a fee plan changes its name, currency and status but never its code, and an unknown id is not found")
    class Update {
        @Test
        void anUpdateKeepsTheCode() {
            when(feePlanRepository.findById(4L)).thenReturn(Optional.of(existingPlan()));

            service.update(4L, FeePlanUpdateRequest.builder().name("Premium").currencyId((short) 2)
                    .status(FeePlanStatus.INACTIVE).build());

            ArgumentCaptor<FeePlan> saved = ArgumentCaptor.forClass(FeePlan.class);
            verify(feePlanRepository).save(saved.capture());
            assertThat(saved.getValue().getCode()).isEqualTo("STANDARD");
            assertThat(saved.getValue().getName()).isEqualTo("Premium");
            assertThat(saved.getValue().getCurrencyId()).isEqualTo((short) 2);
            assertThat(saved.getValue().getStatus()).isEqualTo(FeePlanStatus.INACTIVE);
            assertThat(saved.getValue().getStatusDescription()).isEqualTo(FeePlanStatus.INACTIVE.description());
        }

        @Test
        void anUnknownIdIsMissingAndNothingIsSaved() {
            when(feePlanRepository.findById(9L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.update(9L, FeePlanUpdateRequest.builder().name("x").build()))
                    .isInstanceOf(MissingRecordException.class);
            verify(feePlanRepository, never()).save(any());
        }
    }
}
