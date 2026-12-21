package com.stride.platform.service;

import com.stride.payout.dto.PayoutLookupNames;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.function.Function;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.PayoutRepository;
import com.stride.platform.dto.PayoutReconciliationResponse;
import com.stride.shared.dto.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ops-facing worklist of payouts whose provider outcome is UNKNOWN, oldest first - these are the
 * ones that have waited longest without a definite result and so are most overdue for manual
 * reconciliation.
 */
@Service
@RequiredArgsConstructor
public class PayoutReconciliationService {
    private final PayoutRepository payouts;

    public PageResponse<PayoutReconciliationResponse> listUnknownPayouts(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be >= 0 and size must be between 1 and 100");
        }
        Page<Payout> result = payouts.findByStatusOrderBySubmittedAtAsc(PayoutStatus.UNKNOWN, PageRequest.of(page, size));
        Map<Long, PayoutLookupNames> names = lookupNamesById(result.getContent());
        return PageResponse.of(result, payout -> toResponse(payout, payout.getId() == null ? null : names.get(payout.getId())));
    }

    /** One joined read for the whole page's names, never a query per row. */
    private Map<Long, PayoutLookupNames> lookupNamesById(List<Payout> rows) {
        List<Long> ids = rows.stream().map(Payout::getId).filter(Objects::nonNull).toList();
        return ids.isEmpty()
                ? Map.of()
                : payouts.findLookupNamesByIds(ids).stream()
                        .collect(Collectors.toMap(PayoutLookupNames::getPayoutId, Function.identity()));
    }

    private PayoutReconciliationResponse toResponse(Payout payout, PayoutLookupNames names) {
        return new PayoutReconciliationResponse(payout.getPublicId(), payout.getMerchantId(),
                names == null ? null : names.getMerchantTradingName(),
                names == null ? null : names.getMerchantCode(),
                names == null ? null : names.getServiceCode(),
                payout.getMerchantTransactionReference(), payout.getDestinationType(), payout.getDestinationAccount(),
                payout.getAmount(), payout.getCurrency(), payout.getProviderRequestId(),
                payout.getProviderTransactionId(), payout.getSubmittedAt(), payout.getStatus(),
                payout.getStatusDescription(), payout.getPayoutType(),
                names == null ? null : names.getPayoutAccountIdentifier(),
                names == null ? null : names.getPayoutAccountName(),
                names == null ? null : names.getProviderName());
    }
}
