package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.PayoutRepository;
import com.stride.platform.dto.PayoutReconciliationResponse;
import com.stride.shared.dto.PageResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class PayoutReconciliationServiceTest {
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final PayoutReconciliationService service = new PayoutReconciliationService(payouts);

    @Test
    void listsOnlyUnknownStatusPayouts() {
        Payout payout = new Payout();
        payout.setPublicId(UUID.randomUUID());
        payout.setMerchantId(5L);
        payout.setStatus(PayoutStatus.UNKNOWN);
        when(payouts.findByStatusOrderBySubmittedAtAsc(eq(PayoutStatus.UNKNOWN), any()))
                .thenReturn(new PageImpl<>(List.of(payout), PageRequest.of(0, 20), 1));

        PageResponse<PayoutReconciliationResponse> result = service.unknownPayouts(0, 20);

        assertThat(result.getContent()).singleElement()
                .extracting(PayoutReconciliationResponse::getStatus).isEqualTo(PayoutStatus.UNKNOWN);
    }
}
