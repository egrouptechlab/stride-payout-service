package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.MerchantServiceStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import com.stride.platform.repository.MerchantConfigRepository;
import com.stride.shared.exception.MissingRecordException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("MerchantConfigReadService")
class MerchantConfigReadServiceTest {
    private static final Long MERCHANT_ID = 7L;

    private static final Long SERVICE_ID = 70L;

    @Mock
    private MerchantRepository merchantRepository;

    @Mock
    private MerchantServiceRepository merchantServiceRepository;

    @Mock
    private MerchantConfigRepository merchantConfigRepository;

    @InjectMocks
    private MerchantConfigReadService service;

    private Merchant merchant(boolean deleted) {
        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT_ID);
        merchant.setDeleted(deleted);
        return merchant;
    }

    private MerchantService payoutService() {
        MerchantService merchantService = new MerchantService();
        merchantService.setId(SERVICE_ID);
        merchantService.setMerchantId(MERCHANT_ID);
        merchantService.setServiceCode("MOBILE_MONEY");
        merchantService.setMinAmount(new BigDecimal("10.00"));
        merchantService.setMaxAmount(new BigDecimal("250000.00"));
        merchantService.setStatus(MerchantServiceStatus.ACTIVE);
        return merchantService;
    }

    @Nested
    @DisplayName("An unknown merchant, or another merchant's service, is not found")
    class NotFound {
        @Test
        @DisplayName("treats an unknown merchant id as not found")
        void getMerchant_unknownId_throws() {
            when(merchantConfigRepository.findViewById(MERCHANT_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getMerchant(MERCHANT_ID)).isInstanceOf(MissingRecordException.class);
        }

        @Test
        @DisplayName("treats another merchant's service as not found")
        void getService_ofAnotherMerchant_throws() {
            when(merchantServiceRepository.findByIdAndMerchantId(SERVICE_ID, MERCHANT_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getService(MERCHANT_ID, SERVICE_ID))
                    .isInstanceOf(MissingRecordException.class);
        }
    }

    @Nested
    @DisplayName("A merchant's services are listed only while the merchant exists and is not soft-deleted")
    class Services {
        @Test
        @DisplayName("lists a merchant's services, but not for a missing or soft-deleted merchant")
        void listServices_onlyForALiveMerchant() {
            when(merchantRepository.findById(MERCHANT_ID)).thenReturn(Optional.of(merchant(false)));
            when(merchantServiceRepository.findByMerchantIdOrderByServiceCodeAsc(MERCHANT_ID))
                    .thenReturn(List.of(payoutService()));

            assertThat(service.listServices(MERCHANT_ID))
                    .singleElement()
                    .satisfies(dto -> {
                        assertThat(dto.getServiceCode()).isEqualTo("MOBILE_MONEY");
                        assertThat(dto.getMaxAmount()).isEqualByComparingTo("250000.00");
                    });

            when(merchantRepository.findById(MERCHANT_ID)).thenReturn(Optional.of(merchant(true)));
            assertThatThrownBy(() -> service.listServices(MERCHANT_ID)).isInstanceOf(MissingRecordException.class);
        }
    }
}
