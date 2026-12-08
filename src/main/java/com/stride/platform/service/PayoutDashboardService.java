package com.stride.platform.service;

import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.provider.spi.PayoutAttemptState;
import com.stride.platform.dto.PayoutCompletedBucketRow;
import com.stride.platform.dto.PayoutCompletionTimeRow;
import com.stride.platform.dto.PayoutDashboardDto;
import com.stride.platform.dto.PayoutDashboardDto.Bucket;
import com.stride.platform.dto.PayoutDashboardDto.CompletionSeconds;
import com.stride.platform.dto.PayoutDashboardDto.FailureCode;
import com.stride.platform.dto.PayoutDashboardDto.Paid;
import com.stride.platform.dto.PayoutDashboardDto.PaidOut;
import com.stride.platform.dto.PayoutDashboardDto.Payouts;
import com.stride.platform.dto.PayoutDashboardDto.Previous;
import com.stride.platform.dto.PayoutDashboardDto.Provider;
import com.stride.platform.dto.PayoutDashboardDto.ProviderSuccess;
import com.stride.platform.dto.PayoutDashboardDto.Series;
import com.stride.platform.dto.PayoutDashboardDto.SuccessRate;
import com.stride.platform.dto.PayoutDashboardDto.TopMerchant;
import com.stride.platform.dto.PayoutDashboardFilterDto;
import com.stride.platform.dto.PayoutFailureCodeRow;
import com.stride.platform.dto.PayoutMerchantPaidRow;
import com.stride.platform.dto.PayoutProviderOutcomeRow;
import com.stride.platform.dto.PayoutStatusCountRow;
import com.stride.platform.repository.PayoutDashboardRepository;
import com.stride.shared.config.TimeConfig;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The ops payouts dashboard: aggregates over one period of EAT days and the same number of days
 * just before it. Timestamps are EAT local times ({@link TimeConfig#ZONE}), so a day is
 * {@code [day 00:00, next day 00:00)}. Money is summed as {@link BigDecimal} per currency and
 * written as a plain decimal string, so nothing is rounded and currencies never mix.
 *
 * <p>Range bounds are bound as EAT and converted by Hibernate, but the hour and date the
 * bucket query groups by are computed in SQL on the stored values, which are in
 * {@code hibernate.jdbc.time_zone} (UTC). Each stored hour is therefore shifted into EAT here;
 * EAT has a whole-hour offset and no daylight saving, so every stored hour is exactly one EAT hour.
 */
@Service
public class PayoutDashboardService {
    /** Longest period one request may cover, so a dashboard read stays a bounded aggregate. */
    static final int MAX_DAYS = 366;
    /** Periods longer than this are bucketed by week instead of by day. */
    static final int MAX_DAY_BUCKETS = 90;
    static final int TOP = 10;

    private static final Set<PayoutStatus> ENDED = EnumSet.of(PayoutStatus.SUCCESS, PayoutStatus.FAILED);
    private static final Set<PayoutAttemptState> ENDING_ATTEMPT =
            EnumSet.of(PayoutAttemptState.SETTLED, PayoutAttemptState.REJECTED);
    private static final String NO_CODE = "UNSPECIFIED";
    private static final DateTimeFormatter INSTANT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final PayoutDashboardRepository repository;
    private final Clock clock;
    private final ZoneId storageZone;

    public PayoutDashboardService(PayoutDashboardRepository repository, Clock clock,
            @Value("${spring.jpa.properties.hibernate.jdbc.time_zone:UTC}") String storageZone) {
        this.repository = repository;
        this.clock = clock;
        this.storageZone = ZoneId.of(storageZone);
    }

    @Transactional(readOnly = true)
    public PayoutDashboardDto load(PayoutDashboardFilterDto filters) {
        LocalDate fromDay = filters.getFromDay();
        LocalDate toDay = filters.getToDay();
        if (toDay.isBefore(fromDay)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "toDay must be on or after fromDay");
        }
        int days = (int) ChronoUnit.DAYS.between(fromDay, toDay) + 1;
        if (days > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the period may cover at most " + MAX_DAYS + " days");
        }
        Unit unit = days == 1 ? Unit.HOUR : days > MAX_DAY_BUCKETS ? Unit.WEEK : Unit.DAY;
        Scope scope = new Scope(filters);

        LocalDateTime start = fromDay.atStartOfDay();
        LocalDateTime end = toDay.plusDays(1).atStartOfDay();
        LocalDate previousFrom = fromDay.minusDays(days);
        LocalDateTime previousStart = previousFrom.atStartOfDay();
        LocalDateTime previousEnd = start;
        LocalDateTime now = LocalDateTime.now(clock);
        if (!now.isBefore(start) && now.isBefore(end)) {
            // A live period has only run until now: compare it with the same elapsed time before it.
            previousEnd = previousStart.plus(Duration.between(start, now));
        }

        List<PayoutCompletedBucketRow> ended = scope.completedBuckets(start, end);
        List<PayoutCompletedBucketRow> previousEnded = scope.completedBuckets(previousStart, previousEnd);

        Previous previous = new Previous(previousFrom.toString(), fromDay.minusDays(1).toString(),
                paidOut(previousEnded), successRate(previousEnded),
                completionSeconds(scope.completionTimes(previousStart, previousEnd)),
                series(unit, previousFrom, days, previousEnded, storageZone));

        return new PayoutDashboardDto(
                paidOut(ended),
                successRate(ended),
                completionSeconds(scope.completionTimes(start, end)),
                payouts(scope, start, end),
                providerSuccess(scope, start, end),
                failureCodes(scope, start, end),
                topMerchants(scope, start, end),
                series(unit, fromDay, days, ended, storageZone),
                previous);
    }

    private static List<PaidOut> paidOut(List<PayoutCompletedBucketRow> rows) {
        Map<String, Sum> byCurrency = new TreeMap<>();
        for (PayoutCompletedBucketRow row : rows) {
            if (row.getStatus() == PayoutStatus.SUCCESS) {
                byCurrency.computeIfAbsent(row.getCurrency(), currency -> new Sum()).add(row);
            }
        }
        return byCurrency.entrySet().stream()
                .map(entry -> new PaidOut(entry.getKey(), entry.getValue().count,
                        plain(entry.getValue().amount), plain(entry.getValue().fees)))
                .toList();
    }

    private static SuccessRate successRate(List<PayoutCompletedBucketRow> rows) {
        long success = 0;
        long ended = 0;
        for (PayoutCompletedBucketRow row : rows) {
            ended += row.getCount();
            if (row.getStatus() == PayoutStatus.SUCCESS) success += row.getCount();
        }
        return new SuccessRate(success, ended, rateBps(success, ended));
    }

    /** Nearest-rank percentiles of whole seconds from request ({@code createdAt}) to completion. */
    static CompletionSeconds completionSeconds(List<PayoutCompletionTimeRow> rows) {
        long[] seconds = rows.stream()
                .mapToLong(row -> Math.max(0, Duration.between(row.getCreatedAt(), row.getCompletedAt()).toSeconds()))
                .sorted()
                .toArray();
        if (seconds.length == 0) return new CompletionSeconds(0, null, null);
        return new CompletionSeconds(seconds.length, percentile(seconds, 50), percentile(seconds, 95));
    }

    private static long percentile(long[] sorted, int percent) {
        int rank = (int) Math.ceil(percent / 100.0 * sorted.length);
        return sorted[Math.max(rank, 1) - 1];
    }

    private static Payouts payouts(Scope scope, LocalDateTime start, LocalDateTime end) {
        Map<PayoutStatus, Long> counts = new EnumMap<>(PayoutStatus.class);
        scope.submittedByStatus(start, end).forEach(row -> counts.merge(row.getStatus(), row.getCount(), Long::sum));
        Map<String, Long> byStatus = new LinkedHashMap<>();
        counts.forEach((status, count) -> byStatus.put(status.name(), count));
        return new Payouts(counts.values().stream().mapToLong(Long::longValue).sum(), byStatus);
    }

    private static List<ProviderSuccess> providerSuccess(Scope scope, LocalDateTime start, LocalDateTime end) {
        Map<Long, ProviderCounts> byProvider = new LinkedHashMap<>();
        for (PayoutProviderOutcomeRow row : scope.endedByProvider(start, end)) {
            ProviderCounts counts = byProvider.computeIfAbsent(row.getProviderId(), id -> new ProviderCounts(row));
            if (row.getStatus() == PayoutStatus.SUCCESS) counts.success += row.getCount();
            else counts.failed += row.getCount();
        }
        for (PayoutProviderOutcomeRow row : scope.unknownByProvider(start, end)) {
            byProvider.computeIfAbsent(row.getProviderId(), id -> new ProviderCounts(row)).unknown += row.getCount();
        }
        return byProvider.values().stream()
                .sorted(Comparator.comparingLong((ProviderCounts counts) -> counts.success + counts.failed + counts.unknown)
                        .reversed().thenComparing(counts -> counts.provider.getCode()))
                .map(counts -> new ProviderSuccess(counts.provider, counts.success, counts.failed, 0, counts.unknown,
                        rateBps(counts.success, counts.success + counts.failed)))
                .toList();
    }

    private static List<FailureCode> failureCodes(Scope scope, LocalDateTime start, LocalDateTime end) {
        return scope.failureCodes(start, end).stream()
                .map(row -> new FailureCode(row.getResultCode() == null ? NO_CODE : row.getResultCode(), row.getCount()))
                .toList();
    }

    /** The {@link #TOP} merchants by amount paid within each currency; rows arrive per currency, largest first. */
    private static List<TopMerchant> topMerchants(Scope scope, LocalDateTime start, LocalDateTime end) {
        Map<String, Integer> taken = new TreeMap<>();
        List<TopMerchant> top = new ArrayList<>();
        for (PayoutMerchantPaidRow row : scope.paidByMerchant(start, end)) {
            if (taken.merge(row.getCurrency(), 1, Integer::sum) <= TOP) {
                top.add(new TopMerchant(row.getMerchantId(), row.getMerchantName(), row.getCurrency(), row.getCount(),
                        plain(row.getAmount())));
            }
        }
        return top;
    }

    /** Every bucket of the period from {@code fromDay}, empty or not, each starting on an EAT boundary. */
    static Series series(Unit unit, LocalDate fromDay, int days, List<PayoutCompletedBucketRow> rows,
            ZoneId storageZone) {
        LocalDateTime first = fromDay.atStartOfDay();
        LocalDateTime end = fromDay.plusDays(days).atStartOfDay();
        Map<LocalDateTime, BucketCounts> buckets = new LinkedHashMap<>();
        for (LocalDateTime at = first; at.isBefore(end); at = unit.next(at)) {
            buckets.put(at, new BucketCounts());
        }
        for (PayoutCompletedBucketRow row : rows) {
            BucketCounts bucket = buckets.get(unit.bucketOf(first, eatHour(row, storageZone)));
            if (bucket == null) continue;
            bucket.ended += row.getCount();
            if (row.getStatus() == PayoutStatus.SUCCESS) {
                bucket.success += row.getCount();
                bucket.paid.computeIfAbsent(row.getCurrency(), currency -> new Sum()).add(row);
            }
        }
        List<Bucket> out = new ArrayList<>(buckets.size());
        buckets.forEach((at, counts) -> out.add(new Bucket(
                at.atZone(TimeConfig.ZONE).format(INSTANT),
                counts.paid.entrySet().stream()
                        .map(entry -> new Paid(entry.getKey(), entry.getValue().count, plain(entry.getValue().amount)))
                        .toList(),
                rateBps(counts.success, counts.ended))));
        return new Series(unit.label, out);
    }

    /** The EAT hour a bucket row's stored (storage-zone) date and hour fall in. */
    static LocalDateTime eatHour(PayoutCompletedBucketRow row, ZoneId storageZone) {
        return row.getDay().atTime(row.getHour() == null ? 0 : row.getHour(), 0)
                .atZone(storageZone).withZoneSameInstant(TimeConfig.ZONE).toLocalDateTime();
    }

    /** {@code success * 10000 / ended}, rounded half up; null when nothing ended. */
    static Integer rateBps(long success, long ended) {
        if (ended == 0) return null;
        return (int) ((success * 20_000 + ended) / (2 * ended));
    }

    private static String plain(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).toPlainString();
    }

    enum Unit {
        HOUR("hour"), DAY("day"), WEEK("week");

        final String label;

        Unit(String label) {
            this.label = label;
        }

        LocalDateTime next(LocalDateTime at) {
            return switch (this) {
                case HOUR -> at.plusHours(1);
                case DAY -> at.plusDays(1);
                case WEEK -> at.plusWeeks(1);
            };
        }

        /** Weeks run seven days from the period's first day, so the last one may be short. */
        LocalDateTime bucketOf(LocalDateTime first, LocalDateTime eatHour) {
            return switch (this) {
                case HOUR -> eatHour;
                case DAY -> eatHour.toLocalDate().atStartOfDay();
                case WEEK -> first.plusWeeks(ChronoUnit.DAYS.between(first.toLocalDate(), eatHour.toLocalDate()) / 7);
            };
        }
    }

    private static final class Sum {
        long count;
        BigDecimal amount = BigDecimal.ZERO;
        BigDecimal fees = BigDecimal.ZERO;

        void add(PayoutCompletedBucketRow row) {
            count += row.getCount();
            if (row.getAmount() != null) amount = amount.add(row.getAmount());
            if (row.getMerchantCharges() != null) fees = fees.add(row.getMerchantCharges());
        }
    }

    private static final class BucketCounts {
        long success;
        long ended;
        final Map<String, Sum> paid = new TreeMap<>();
    }

    private static final class ProviderCounts {
        final Provider provider;
        long success;
        long failed;
        long unknown;

        ProviderCounts(PayoutProviderOutcomeRow row) {
            provider = new Provider(row.getProviderId(), row.getProviderCode(), row.getProviderName());
        }
    }

    /** The request's optional filters, bound once and passed to every query. */
    private final class Scope {
        private final PayoutDashboardFilterDto filters;

        Scope(PayoutDashboardFilterDto filters) {
            this.filters = filters;
        }

        List<PayoutCompletedBucketRow> completedBuckets(LocalDateTime from, LocalDateTime to) {
            return repository.completedBuckets(ENDED, from, to, filters.getMerchantId(),
                    filters.getDestinationType(), filters.getPayoutType());
        }

        List<PayoutStatusCountRow> submittedByStatus(LocalDateTime from, LocalDateTime to) {
            return repository.submittedByStatus(from, to, filters.getMerchantId(), filters.getDestinationType(),
                    filters.getPayoutType());
        }

        List<PayoutProviderOutcomeRow> endedByProvider(LocalDateTime from, LocalDateTime to) {
            return repository.endedByProvider(ENDED, ENDING_ATTEMPT, from, to, filters.getMerchantId(),
                    filters.getDestinationType(), filters.getPayoutType());
        }

        List<PayoutProviderOutcomeRow> unknownByProvider(LocalDateTime from, LocalDateTime to) {
            return repository.unknownByProvider(PayoutStatus.UNKNOWN, PayoutAttemptState.UNKNOWN, from, to,
                    filters.getMerchantId(), filters.getDestinationType(), filters.getPayoutType());
        }

        List<PayoutFailureCodeRow> failureCodes(LocalDateTime from, LocalDateTime to) {
            return repository.failureCodes(PayoutStatus.FAILED, from, to, filters.getMerchantId(),
                    filters.getDestinationType(), filters.getPayoutType(), PageRequest.of(0, TOP));
        }

        List<PayoutMerchantPaidRow> paidByMerchant(LocalDateTime from, LocalDateTime to) {
            return repository.paidByMerchant(PayoutStatus.SUCCESS, from, to, filters.getMerchantId(),
                    filters.getDestinationType(), filters.getPayoutType());
        }

        List<PayoutCompletionTimeRow> completionTimes(LocalDateTime from, LocalDateTime to) {
            return repository.completionTimes(PayoutStatus.SUCCESS, from, to, filters.getMerchantId(),
                    filters.getDestinationType(), filters.getPayoutType());
        }
    }
}
