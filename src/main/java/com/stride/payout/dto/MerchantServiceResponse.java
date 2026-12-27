package com.stride.payout.dto;

import java.math.BigDecimal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * One of the caller's own payout services, for the merchant portal's service-code picker on a new
 * payout. A payout for a merchant must name one of these (`PayoutRequestService.resolveCaller`);
 * amounts are whole units at scale 2, as stored.
 */
@Getter
@RequiredArgsConstructor
public class MerchantServiceResponse {
    private final String serviceCode;
    private final BigDecimal minAmount;
    private final BigDecimal maxAmount;
    private final String status;
}
