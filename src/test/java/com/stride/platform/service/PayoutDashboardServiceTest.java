package com.stride.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.enums.PayoutStatus;
import com.stride.platform.dto.PayoutCompletedBucketRow;
import com.stride.platform.dto.PayoutCompletionTimeRow;
import com.stride.platform.dto.PayoutDashboardDto;
import com.stride.platform.dto.PayoutDashboardDto.Bucket;
import com.stride.platform.dto.PayoutDashboardDto.PaidOut;
import com.stride.platform.dto.PayoutDashboardFilterDto;
import com.stride.platform.dto.PayoutMerchantPaidRow;
import com.stride.platform.dto.PayoutProviderOutcomeRow;
import com.stride.platform.dto.PayoutStatusCountRow;
import com.stride.platform.repository.PayoutDashboardRepository;
import com.stride.shared.config.TimeConfig;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class PayoutDashboardServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);
    /** 13:00 EAT on {@link #TODAY}. */
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(13, 0).atZone(TimeConfig.ZONE).toInstant(),
            TimeConfig.ZONE);

    private final PayoutDashboardRepository repository = mock(PayoutDashboardRepository.class);
    /** Rows here are stored in EAT, so their hours are the buckets'; {@code StoredInUtc} covers the real shift. */
    private final PayoutDashboardService service = dashboardService(repository, CLOCK, "Africa/Nairobi");
    private final PayoutDashboardService utcStored = dashboardService(repository, CLOCK, "UTC");

    /** {@code storageZoneId} is normally bound by {@code @Value}; tests set it directly and run {@code init()} themselves. */
    private static PayoutDashboardService dashboardService(PayoutDashboardRepository repository, Clock clock, String storageZoneId) {
        PayoutDashboardService service = new PayoutDashboardService(repository, clock);
        service.storageZoneId = storageZoneId;
        service.init();
        return service;
    }

    private static PayoutDashboardFilterDto period(LocalDate from, LocalDate to) {
        PayoutDashboardFilterDto filters = new PayoutDashboardFilterDto();
        filters.setFromDay(from);
        filters.setToDay(to);
        return filters;
    }

    private static PayoutCompletedBucketRow row(LocalDate day, int hour, PayoutStatus status, String currency,
            long count, String amount, String fees) {
        return new PayoutCompletedBucketRow(day, hour, status, currency, count, new BigDecimal(amount),
                new BigDecimal(fees));
    }

    private void completedInPeriod(LocalDateTime from, List<PayoutCompletedBucketRow> rows) {
        when(repository.completedBuckets(any(), eq(from), any(), any(), any(), any())).thenReturn(rows);
    }

    @Nested
    @DisplayName("An empty period gives empty lists, zero counts and every bucket, never an error")
    class EmptyPeriod {
        @Test
        void everyFigureIsEmptyOrZero() {
            PayoutDashboardDto result = service.load(period(TODAY, TODAY));

            assertThat(result.getPaidOut()).isEmpty();
            assertThat(result.getSuccessRate()).isEqualTo(new PayoutDashboardDto.SuccessRate(0, 0, null));
            assertThat(result.getCompletionSeconds()).isEqualTo(new PayoutDashboardDto.CompletionSeconds(0, null, null));
            assertThat(result.getPayouts().getTotal()).isZero();
            assertThat(result.getPayouts().getByStatus()).isEmpty();
            assertThat(result.getProviderSuccess()).isEmpty();
            assertThat(result.getFailureCodes()).isEmpty();
            assertThat(result.getTopMerchants()).isEmpty();
            assertThat(result.getSeries().getUnit()).isEqualTo("hour");
            assertThat(result.getSeries().getBuckets()).hasSize(24)
                    .allSatisfy(bucket -> {
                        assertThat(bucket.getPaid()).isEmpty();
                        assertThat(bucket.getSuccessRateBps()).isNull();
                    });
            assertThat(result.getPrevious().getPaidOut()).isEmpty();
            assertThat(result.getPrevious().getSeries().getBuckets()).hasSize(24);
        }
    }

    @Nested
    @DisplayName("Money is summed exactly per currency and written as a plain decimal string")
    class Money {
        @Test
        void twoCurrenciesAreSummedSeparatelyAndNeverTogether() {
            completedInPeriod(TODAY.atStartOfDay(), List.of(
                    row(TODAY, 9, PayoutStatus.SUCCESS, "KES", 3, "6000.00", "20.00"),
                    row(TODAY, 10, PayoutStatus.SUCCESS, "KES", 2, "400.00", "5.00"),
                    row(TODAY, 10, PayoutStatus.SUCCESS, "USD", 1, "12.50", "0.25"),
                    row(TODAY, 11, PayoutStatus.FAILED, "KES", 1, "999.00", "0.00")));

            PayoutDashboardDto result = service.load(period(TODAY, TODAY));

            assertThat(result.getPaidOut()).containsExactly(
                    new PaidOut("KES", 5, "6400.00", "25.00"),
                    new PaidOut("USD", 1, "12.50", "0.25"));
            Bucket ten = result.getSeries().getBuckets().get(10);
            assertThat(ten.getPaid()).extracting(PayoutDashboardDto.Paid::getCurrency).containsExactly("KES", "USD");
        }

        @Test
        void sumsBeyondTwoToTheFiftyThirdStayExact() {
            completedInPeriod(TODAY.atStartOfDay(), List.of(
                    row(TODAY, 1, PayoutStatus.SUCCESS, "KES", 1, "9007199254740993.01", "0.01"),
                    row(TODAY, 2, PayoutStatus.SUCCESS, "KES", 1, "9007199254740993.02", "0.02")));

            PayoutDashboardDto result = service.load(period(TODAY, TODAY));

            assertThat(result.getPaidOut()).containsExactly(new PaidOut("KES", 2, "18014398509481986.03", "0.03"));
            assertThat(result.getSeries().getBuckets().get(1).getPaid().get(0).getAmount()).isEqualTo("9007199254740993.01");
        }

        @Test
        void weekBucketsAddTheirDaysExactly() {
            LocalDate from = LocalDate.of(2026, 8, 1);
            completedInPeriod(from.atStartOfDay(), List.of(
                    row(from, 0, PayoutStatus.SUCCESS, "KES", 1, "9007199254740993.01", "0.00"),
                    row(from.plusDays(6), 23, PayoutStatus.SUCCESS, "KES", 1, "0.02", "0.00")));

            PayoutDashboardDto result = service.load(period(from, from.plusDays(99)));

            assertThat(result.getSeries().getUnit()).isEqualTo("week");
            assertThat(result.getSeries().getBuckets().get(0).getPaid().get(0).getAmount()).isEqualTo("9007199254740993.03");
        }
    }

    @Nested
    @DisplayName("The previous period has the same length just before, cut at the same elapsed time while live")
    class Previous {
        @Test
        void aLivePeriodIsComparedWithTheSameElapsedTimeBefore() {
            PayoutDashboardDto result = service.load(period(TODAY, TODAY));

            assertThat(result.getPrevious().getFromDay()).isEqualTo("2026-12-07");
            assertThat(result.getPrevious().getToDay()).isEqualTo("2026-12-07");
            verify(repository).completedBuckets(any(), eq(LocalDate.of(2026, 12, 7).atStartOfDay()),
                    eq(LocalDate.of(2026, 12, 7).atTime(13, 0)), any(), any(), any());
            verify(repository).completionTimes(any(), eq(LocalDate.of(2026, 12, 7).atStartOfDay()),
                    eq(LocalDate.of(2026, 12, 7).atTime(13, 0)), any(), any(), any());
        }

        @Test
        void aLiveSevenDayPeriodIsCutSevenDaysEarlier() {
            service.load(period(TODAY.minusDays(6), TODAY));

            verify(repository).completedBuckets(any(), eq(LocalDate.of(2026, 11, 25).atStartOfDay()),
                    eq(LocalDate.of(2026, 12, 1).atTime(13, 0)), any(), any(), any());
        }

        @Test
        void aPastPeriodIsComparedWithTheWholeOfThePeriodBefore() {
            PayoutDashboardDto result = service.load(period(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7)));

            assertThat(result.getPrevious().getFromDay()).isEqualTo("2026-11-24");
            assertThat(result.getPrevious().getToDay()).isEqualTo("2026-11-30");
            verify(repository).completedBuckets(any(), eq(LocalDate.of(2026, 11, 24).atStartOfDay()),
                    eq(LocalDate.of(2026, 12, 1).atStartOfDay()), any(), any(), any());
        }
    }

    @Nested
    @DisplayName("Buckets start on EAT boundaries and every one is present")
    class Buckets {
        @Test
        void oneDayIsTwentyFourHoursFromEatMidnight() {
            completedInPeriod(TODAY.atStartOfDay(), List.of(
                    row(TODAY, 0, PayoutStatus.SUCCESS, "KES", 1, "10.00", "0.00"),
                    row(TODAY, 23, PayoutStatus.SUCCESS, "KES", 1, "20.00", "0.00")));

            List<Bucket> buckets = service.load(period(TODAY, TODAY)).getSeries().getBuckets();

            assertThat(buckets.get(0).getStart()).isEqualTo("2026-12-08T00:00:00+03:00");
            assertThat(buckets.get(0).getPaid().get(0).getAmount()).isEqualTo("10.00");
            assertThat(buckets.get(23).getStart()).isEqualTo("2026-12-08T23:00:00+03:00");
            assertThat(buckets.get(23).getPaid().get(0).getAmount()).isEqualTo("20.00");
            assertThat(buckets.get(12).getPaid()).isEmpty();
        }

        @Test
        void severalDaysAreDayBucketsIncludingEmptyDays() {
            LocalDate from = LocalDate.of(2026, 12, 1);
            completedInPeriod(from.atStartOfDay(), List.of(
                    row(from.plusDays(2), 23, PayoutStatus.SUCCESS, "KES", 1, "10.00", "0.00"),
                    row(from.plusDays(2), 23, PayoutStatus.FAILED, "KES", 1, "10.00", "0.00")));

            PayoutDashboardDto.Series series = service.load(period(from, from.plusDays(6))).getSeries();

            assertThat(series.getUnit()).isEqualTo("day");
            assertThat(series.getBuckets()).extracting(Bucket::getStart).containsExactly(
                    "2026-12-01T00:00:00+03:00", "2026-12-02T00:00:00+03:00", "2026-12-03T00:00:00+03:00",
                    "2026-12-04T00:00:00+03:00", "2026-12-05T00:00:00+03:00", "2026-12-06T00:00:00+03:00",
                    "2026-12-07T00:00:00+03:00");
            assertThat(series.getBuckets().get(2).getSuccessRateBps()).isEqualTo(5000);
            assertThat(series.getBuckets().get(3).getSuccessRateBps()).isNull();
        }

        @Test
        void overNinetyDaysAreWeeksFromTheFirstDayWithAShortLastWeek() {
            LocalDate from = LocalDate.of(2026, 8, 1);

            List<Bucket> buckets = service.load(period(from, from.plusDays(99))).getSeries().getBuckets();

            assertThat(buckets).hasSize(15);
            assertThat(buckets.get(1).getStart()).isEqualTo("2026-08-08T00:00:00+03:00");
            assertThat(buckets.get(14).getStart()).isEqualTo("2026-11-07T00:00:00+03:00");
        }

        @Test
        void theDayEndsAtTheNextEatMidnight() {
            service.load(period(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7)));

            verify(repository).completedBuckets(any(), eq(LocalDate.of(2026, 12, 1).atStartOfDay()),
                    eq(LocalDate.of(2026, 12, 8).atStartOfDay()), any(), any(), any());
        }
    }

    @Nested
    @DisplayName("Stored UTC hours land in the EAT bucket they belong to")
    class StoredInUtc {
        @Test
        void utcTwentyOneHundredTheDayBeforeIsEatMidnight() {
            completedInPeriod(TODAY.atStartOfDay(), List.of(
                    row(TODAY.minusDays(1), 21, PayoutStatus.SUCCESS, "KES", 1, "10.00", "0.00"),
                    row(TODAY, 20, PayoutStatus.SUCCESS, "KES", 1, "20.00", "0.00")));

            List<Bucket> buckets = utcStored.load(period(TODAY, TODAY)).getSeries().getBuckets();

            assertThat(buckets.get(0).getStart()).isEqualTo("2026-12-08T00:00:00+03:00");
            assertThat(buckets.get(0).getPaid().get(0).getAmount()).isEqualTo("10.00");
            assertThat(buckets.get(23).getPaid().get(0).getAmount()).isEqualTo("20.00");
            assertThat(buckets.get(21).getPaid()).isEmpty();
        }

        @Test
        void aPayoutPaidJustAfterEatMidnightCountsOnThatEatDay() {
            LocalDate from = LocalDate.of(2026, 12, 1);
            // 21:01 UTC on 3 Dec is 00:01 EAT on 4 Dec.
            completedInPeriod(from.atStartOfDay(), List.of(
                    row(LocalDate.of(2026, 12, 3), 21, PayoutStatus.SUCCESS, "KES", 1, "10.00", "0.00")));

            List<Bucket> buckets = utcStored.load(period(from, from.plusDays(6))).getSeries().getBuckets();

            assertThat(buckets.get(2).getPaid()).isEmpty();
            assertThat(buckets.get(3).getStart()).isEqualTo("2026-12-04T00:00:00+03:00");
            assertThat(buckets.get(3).getPaid().get(0).getAmount()).isEqualTo("10.00");
        }
    }

    @Nested
    @DisplayName("Rates, percentiles, providers and merchants")
    class Figures {
        @Test
        void ratesRoundHalfUpInBasisPoints() {
            assertThat(PayoutDashboardService.rateBps(5, 6)).isEqualTo(8333);
            assertThat(PayoutDashboardService.rateBps(2, 3)).isEqualTo(6667);
            assertThat(PayoutDashboardService.rateBps(1, 8)).isEqualTo(1250);
            assertThat(PayoutDashboardService.rateBps(0, 0)).isNull();
        }

        @Test
        void completionPercentilesAreNearestRank() {
            LocalDateTime t = TODAY.atStartOfDay();
            List<PayoutCompletionTimeRow> rows = IntStream.rangeClosed(1, 20)
                    .mapToObj(i -> new PayoutCompletionTimeRow(t, t.plusSeconds(i * 10L)))
                    .toList();

            PayoutDashboardDto.CompletionSeconds seconds = PayoutDashboardService.completionSeconds(rows);

            assertThat(seconds).isEqualTo(new PayoutDashboardDto.CompletionSeconds(20, 100L, 190L));
        }

        @Test
        void providersCombineEndedAndUnknownOutcomes() {
            when(repository.endedByProvider(any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of(
                    new PayoutProviderOutcomeRow(1L, "SAF_KE", "Safaricom", PayoutStatus.SUCCESS, 5L),
                    new PayoutProviderOutcomeRow(1L, "SAF_KE", "Safaricom", PayoutStatus.FAILED, 1L)));
            when(repository.unknownByProvider(any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of(
                    new PayoutProviderOutcomeRow(1L, "SAF_KE", "Safaricom", PayoutStatus.UNKNOWN, 2L),
                    new PayoutProviderOutcomeRow(2L, "IMBANK", "I&M Bank", PayoutStatus.UNKNOWN, 1L)));

            List<PayoutDashboardDto.ProviderSuccess> providers = service.load(period(TODAY, TODAY)).getProviderSuccess();

            assertThat(providers).containsExactly(
                    new PayoutDashboardDto.ProviderSuccess(new PayoutDashboardDto.Provider(1L, "SAF_KE", "Safaricom"),
                            5, 1, 0, 2, 8333),
                    new PayoutDashboardDto.ProviderSuccess(new PayoutDashboardDto.Provider(2L, "IMBANK", "I&M Bank"),
                            0, 0, 0, 1, null));
        }

        @Test
        void topMerchantsKeepTenPerCurrency() {
            List<PayoutMerchantPaidRow> rows = new ArrayList<>();
            for (long id = 1; id <= 12; id++) {
                rows.add(new PayoutMerchantPaidRow(id, "M" + id, "KES", 1L, new BigDecimal(1000 - id)));
            }
            rows.add(new PayoutMerchantPaidRow(1L, "M1", "USD", 1L, new BigDecimal("5.00")));
            when(repository.paidByMerchant(any(), any(), any(), any(), any(), any())).thenReturn(rows);

            List<PayoutDashboardDto.TopMerchant> top = service.load(period(TODAY, TODAY)).getTopMerchants();

            assertThat(top).filteredOn(m -> m.getCurrency().equals("KES")).hasSize(10);
            assertThat(top).filteredOn(m -> m.getCurrency().equals("USD")).hasSize(1);
        }

        @Test
        void payoutCountsComeFromTheSubmittedDay() {
            when(repository.submittedByStatus(any(), any(), any(), any(), any())).thenReturn(List.of(
                    new PayoutStatusCountRow(PayoutStatus.SUCCESS, 5L),
                    new PayoutStatusCountRow(PayoutStatus.FAILED, 1L)));

            PayoutDashboardDto.Payouts payouts = service.load(period(TODAY, TODAY)).getPayouts();

            assertThat(payouts.getTotal()).isEqualTo(6);
            assertThat(payouts.getByStatus()).containsEntry("SUCCESS", 5L).containsEntry("FAILED", 1L);
            verify(repository).submittedByStatus(eq(TODAY.atStartOfDay()), eq(TODAY.plusDays(1).atStartOfDay()),
                    any(), any(), any());
        }
    }

    @Nested
    @DisplayName("A period must run forwards and stay bounded")
    class Validation {
        @Test
        void toDayBeforeFromDayIsABadRequest() {
            assertThatThrownBy(() -> service.load(period(TODAY, TODAY.minusDays(1))))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("toDay must be on or after fromDay");
        }

        @Test
        void moreThanAYearIsABadRequest() {
            assertThatThrownBy(() -> service.load(period(TODAY.minusDays(366), TODAY)))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("at most 366 days");
        }
    }
}
