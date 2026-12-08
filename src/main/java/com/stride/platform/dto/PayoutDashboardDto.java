package com.stride.platform.dto;

import java.util.List;
import java.util.Map;
import lombok.Value;

/**
 * The ops payouts dashboard for a period of EAT days. Money is a decimal string, summed exactly
 * and only ever within one currency. Paid figures count SUCCESS payouts by {@code completedAt};
 * {@code payouts} counts by {@code submittedAt}, as the report's status counts do; success rates
 * count ended payouts (SUCCESS or FAILED) by {@code completedAt}.
 */
@Value
public class PayoutDashboardDto {
    List<PaidOut> paidOut;
    SuccessRate successRate;
    CompletionSeconds completionSeconds;
    Payouts payouts;
    List<ProviderSuccess> providerSuccess;
    List<FailureCode> failureCodes;
    List<TopMerchant> topMerchants;
    Series series;
    Previous previous;

    @Value
    public static class PaidOut {
        String currency;
        long count;
        String amount;
        String feeAmount;
    }

    /** {@code rateBps} is {@code success * 10000 / ended}, rounded half up; null when nothing ended. */
    @Value
    public static class SuccessRate {
        long success;
        long ended;
        Integer rateBps;
    }

    /** Seconds from request to completion of the paid payouts; percentiles null when there are none. */
    @Value
    public static class CompletionSeconds {
        long count;
        Long p50;
        Long p95;
    }

    @Value
    public static class Payouts {
        long total;
        Map<String, Long> byStatus;
    }

    @Value
    public static class Provider {
        Long id;
        String code;
        String name;
    }

    @Value
    public static class ProviderSuccess {
        Provider provider;
        long success;
        long failed;
        long returned;
        long unknown;
        Integer successRateBps;
    }

    @Value
    public static class FailureCode {
        String failureCode;
        long count;
    }

    @Value
    public static class TopMerchant {
        Long merchantId;
        String merchantName;
        String currency;
        long count;
        String amount;
    }

    /** {@code unit} is hour, day or week; every bucket in the period is present, empty or not. */
    @Value
    public static class Series {
        String unit;
        List<Bucket> buckets;
    }

    /** {@code start} is the bucket's EAT start as an ISO instant with its offset. */
    @Value
    public static class Bucket {
        String start;
        List<Paid> paid;
        Integer successRateBps;
    }

    @Value
    public static class Paid {
        String currency;
        long count;
        String amount;
    }

    /** The same number of days just before {@code fromDay}, cut at the same elapsed time while the period is live. */
    @Value
    public static class Previous {
        String fromDay;
        String toDay;
        List<PaidOut> paidOut;
        SuccessRate successRate;
        CompletionSeconds completionSeconds;
        Series series;
    }
}
