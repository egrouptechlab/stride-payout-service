package com.stride.platform.service;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.PayoutRepository;
import com.stride.platform.dto.PayoutReconciliationResponse;
import com.stride.shared.dto.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Ops-facing worklist of payouts whose provider outcome is UNKNOWN, oldest first - these are the
 * ones that have waited longest without a definite result and so are most overdue for manual
 * reconciliation.
 */
@Service
@RequiredArgsConstructor
public class PayoutReconciliationService {
    private final PayoutRepository payouts;

    public PageResponse<PayoutReconciliationResponse> unknownPayouts(int page, int size) {
        Page<Payout> result = payouts.findByStatusOrderBySubmittedAtAsc(PayoutStatus.UNKNOWN, PageRequest.of(page, size));
        return PageResponse.of(result, this::toResponse);
    }

    private PayoutReconciliationResponse toResponse(Payout payout) {
        return new PayoutReconciliationResponse(payout.getPublicId(), payout.getMerchantId(),
                payout.getMerchantTransactionReference(), payout.getDestinationType(), payout.getDestinationAccount(),
                payout.getAmount(), payout.getCurrency(), payout.getProviderRequestId(),
                payout.getProviderTransactionId(), payout.getSubmittedAt(), payout.getStatus(),
                payout.getStatusDescription());
    }
}
