package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.PayoutLookupNames;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.PayoutRepository;
import com.stride.platform.dto.PayoutReconciliationResponse;
import com.stride.shared.dto.PageResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.server.ResponseStatusException;

class PayoutReconciliationServiceTest {
    private final PayoutRepository payouts = mock(PayoutRepository.class);

    private final PayoutReconciliationService service = new PayoutReconciliationService(payouts);

    @Nested
    @DisplayName("Only UNKNOWN payouts are listed, each named with its merchant, service and source account")
    class Listing {
        @Test
        void listsOnlyUnknownStatusPayouts() {
            Payout payout = new Payout();
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantId(5L);
            payout.setStatus(PayoutStatus.UNKNOWN);
            when(payouts.findByStatusOrderBySubmittedAtAsc(eq(PayoutStatus.UNKNOWN), any()))
                    .thenReturn(new PageImpl<>(List.of(payout), PageRequest.of(0, 20), 1));

            PageResponse<PayoutReconciliationResponse> result = service.listUnknownPayouts(0, 20);

            assertThat(result.getContent()).singleElement()
                    .extracting(PayoutReconciliationResponse::getStatus).isEqualTo(PayoutStatus.UNKNOWN);
        }

        @Test
        void namesTheMerchantServiceAndSourceAccountOnEachRow() {
            Payout payout = new Payout();
            payout.setId(9L);
            payout.setPublicId(UUID.randomUUID());
            payout.setMerchantId(5L);
            payout.setStatus(PayoutStatus.UNKNOWN);
            payout.setPayoutType(PayoutType.REVERSAL);
            when(payouts.findByStatusOrderBySubmittedAtAsc(eq(PayoutStatus.UNKNOWN), any()))
                    .thenReturn(new PageImpl<>(List.of(payout), PageRequest.of(0, 20), 1));
            when(payouts.findLookupNamesByIds(List.of(9L))).thenReturn(List.of(new PayoutLookupNames(
                    9L, "Acme Water", "ACME01", "payouts", "600111", "Acme B2C float", "Safaricom")));

            PayoutReconciliationResponse row = service.listUnknownPayouts(0, 20).getContent().get(0);

            assertThat(row.getMerchantId()).isEqualTo(5L);
            assertThat(row.getMerchantTradingName()).isEqualTo("Acme Water");
            assertThat(row.getMerchantCode()).isEqualTo("ACME01");
            assertThat(row.getServiceCode()).isEqualTo("payouts");
            assertThat(row.getPayoutAccountIdentifier()).isEqualTo("600111");
            assertThat(row.getPayoutAccountName()).isEqualTo("Acme B2C float");
            assertThat(row.getProviderName()).isEqualTo("Safaricom");
            assertThat(row.getPayoutType()).isEqualTo(PayoutType.REVERSAL);
        }
    }

    @Nested
    @DisplayName("A negative page or a size outside 1 to 100 is a 400")
    class Paging {
        @Test
        void rejectsNegativePage() {
            assertThatThrownBy(() -> service.listUnknownPayouts(-1, 20))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        }

        @Test
        void rejectsSizeOutsideBounds() {
            assertThatThrownBy(() -> service.listUnknownPayouts(0, 0))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
            assertThatThrownBy(() -> service.listUnknownPayouts(0, 101))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        }
    }
}
