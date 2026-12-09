package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.model.Merchant;
import com.stride.payout.repository.MerchantRepository;
import com.stride.platform.dto.MerchantSettingsDto;
import com.stride.platform.dto.MerchantSettingsUpdateRequest;
import com.stride.platform.mapper.MerchantSettingsMapper;
import com.stride.shared.exception.DuplicateRecordException;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MerchantSettingsConfigService")
class MerchantSettingsConfigServiceTest {
    @Mock
    private MerchantRepository merchantRepository;

    @Spy
    private MerchantSettingsMapper merchantSettingsMapper = new MerchantSettingsMapper();

    @InjectMocks
    private MerchantSettingsConfigService service;

    private static Merchant merchant(long id, boolean system) {
        Merchant merchant = new Merchant();
        merchant.setId(id);
        merchant.setSystem(system);
        return merchant;
    }

    private static MerchantSettingsUpdateRequest request(Boolean system) {
        return MerchantSettingsUpdateRequest.builder().merchantCode("STRIDE").industryMcc("6012").system(system).build();
    }

    private void saveReturnsArgument() {
        when(merchantRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Nested
    @DisplayName("The system flag is set only when the request carries it, and only one merchant may hold it")
    class SystemFlag {
        @Test
        @DisplayName("leaves the flag as it is when the request omits it")
        void omitted_keepsFlag() {
            when(merchantRepository.findById(4L)).thenReturn(Optional.of(merchant(4, true)));
            saveReturnsArgument();

            MerchantSettingsDto dto = service.updateSettings(4L, request(null));

            assertThat(dto.isSystem()).isTrue();
            assertThat(dto.getMerchantCode()).isEqualTo("STRIDE");
        }

        @Test
        @DisplayName("flags the merchant when no other merchant is the system merchant")
        void noOtherSystemMerchant_flags() {
            when(merchantRepository.findById(4L)).thenReturn(Optional.of(merchant(4, false)));
            when(merchantRepository.findBySystemTrue()).thenReturn(Optional.empty());
            saveReturnsArgument();

            assertThat(service.updateSettings(4L, request(true)).isSystem()).isTrue();
        }

        @Test
        @DisplayName("refuses with the current one named when another merchant is the system merchant")
        void anotherSystemMerchant_conflicts() {
            when(merchantRepository.findById(4L)).thenReturn(Optional.of(merchant(4, false)));
            when(merchantRepository.findBySystemTrue()).thenReturn(Optional.of(merchant(9, true)));

            assertThatThrownBy(() -> service.updateSettings(4L, request(true)))
                    .isInstanceOf(DuplicateRecordException.class)
                    .hasMessageContaining("Merchant 9");
            verify(merchantRepository, never()).save(any());
        }

        @Test
        @DisplayName("unflags the merchant")
        void false_unflags() {
            when(merchantRepository.findById(9L)).thenReturn(Optional.of(merchant(9, true)));
            saveReturnsArgument();

            assertThat(service.updateSettings(9L, request(false)).isSystem()).isFalse();
        }
    }
}
