package org.lucoenergia.conluz.infrastructure.consumption;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriod;
import org.lucoenergia.conluz.domain.consumption.RecordedConsumptionPeriod;
import org.lucoenergia.conluz.domain.consumption.ReferenceMonthResolver;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.DailyPublishedAggregate;
import org.lucoenergia.conluz.domain.consumption.datadis.metrics.GetDatadisConsumptionAggregateRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.shared.time.MutableClock;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The reference month counts each supply only while it is in its community (ENM-010, #652). The store is stubbed with
 * what the resolver asks it for; the clock is fixed at 2026-10-08, so the window runs from October 2024 to September
 * 2026, read in Europe/Madrid. Supply A is never out; B is out since 15 July 2026, 00:00 in Madrid.
 */
class ReferenceMonthResolverActivityTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Madrid");
    private static final Instant WINDOW_START = midnight(LocalDate.of(2024, 10, 1));
    private static final Instant WINDOW_END = midnight(LocalDate.of(2026, 10, 1));
    private static final LocalDate EXIT = LocalDate.of(2026, 7, 15);

    private final GetDatadisConsumptionAggregateRepository repository =
            mock(GetDatadisConsumptionAggregateRepository.class);
    private final ReferenceMonthResolver resolver =
            new ReferenceMonthResolverImpl(repository, new MutableClock(Instant.parse("2026-10-08T10:00:00Z")));

    private final Supply a = SupplyMother.random().build();
    private final Supply b = SupplyMother.random().build();

    /**
     * B's records go on to September after its exit, an anomaly, while A's last published month is August. B's
     * published records are read only up to its exit, so September is never visited.
     */
    @Test
    @DisplayName("ENM-010 ENM-002 AC6 records of a supply out of its community neither extend its published period "
            + "nor make a month published")
    void recordsInOutHoursDoNotMakeAMonthPublished() {
        when(repository.findPublishedPeriods(List.of(a), WINDOW_START, WINDOW_END)).thenReturn(Map.of(a.getCode(),
                period("2025-01-01T00:00:00Z", "2026-08-31T21:00:00Z")));
        when(repository.findPublishedPeriods(List.of(b), WINDOW_START, midnight(EXIT))).thenReturn(Map.of(b.getCode(),
                period("2025-01-01T00:00:00Z", "2026-07-14T21:00:00Z")));
        when(repository.countPublishedHours(List.of(a), midnight(LocalDate.of(2026, 8, 1)),
                midnight(LocalDate.of(2026, 9, 1)))).thenReturn(Map.of(a.getCode(), 744L));

        assertEquals(Optional.of(YearMonth.of(2026, 8)), resolve());
        verify(repository, never()).findPublishedPeriods(List.of(b), WINDOW_START, WINDOW_END);
    }

    /**
     * In July B is in its community for 14 days, 336 hours, and every one of them is published: July is published
     * for it, although A, whose records end in June, has none there.
     */
    @Test
    @DisplayName("ENM-010 ENM-001 a month is published for a supply from its active hours alone")
    void aMonthIsPublishedFromTheActiveHoursAlone() {
        givenAEndsInJuneAndBReachesJuly();
        givenBJulyDays(336);

        assertEquals(Optional.of(YearMonth.of(2026, 7)), resolve());
    }

    /**
     * B's active days of July hold 300 published hours, below 90 % of its 336 active hours, and its 17 days out hold
     * 408 more, an anomaly. Counting those would publish July; ignoring them, June is resolved from A.
     */
    @Test
    @DisplayName("ENM-010 ENM-001 AC3 published hours in out days do not count towards the threshold")
    void publishedHoursInOutDaysDoNotCountTowardsTheThreshold() {
        givenAEndsInJuneAndBReachesJuly();
        givenBJulyDays(300);
        // B is in its community during the whole of June, so it is counted with A in a single read.
        when(repository.countPublishedHours(List.of(a, b), midnight(LocalDate.of(2026, 6, 1)),
                midnight(LocalDate.of(2026, 7, 1)))).thenReturn(Map.of(a.getCode(), 720L));

        assertEquals(Optional.of(YearMonth.of(2026, 6)), resolve());
    }

    @Test
    @DisplayName("ENM-010 SUP-016 AC10 a supply out of its community during the whole window issues no read")
    void aSupplyOutDuringTheWholeWindowIssuesNoRead() {
        SupplyActivity never = SupplyActivity.of(List.of(new SupplyOutPeriod(null, null)), WINDOW_START, WINDOW_END,
                ZONE);

        assertEquals(Optional.empty(), resolver.resolveLatestPublishedMonth(List.of(b),
                Map.of(SupplyId.of(b.getId()), never), ZONE));
        verify(repository, never()).findPublishedPeriods(any(), any(), any());
    }

    private void givenAEndsInJuneAndBReachesJuly() {
        when(repository.findPublishedPeriods(List.of(a), WINDOW_START, WINDOW_END)).thenReturn(Map.of(a.getCode(),
                period("2025-01-01T00:00:00Z", "2026-06-30T21:00:00Z")));
        when(repository.findPublishedPeriods(List.of(b), WINDOW_START, midnight(EXIT))).thenReturn(Map.of(b.getCode(),
                period("2025-01-01T00:00:00Z", "2026-07-14T21:00:00Z")));
    }

    /**
     * B's July as the daily read returns it: {@code activePublishedHours} spread over its active days, 24 a day from
     * 1 July, and 24 on every day it is out.
     */
    private void givenBJulyDays(long activePublishedHours) {
        List<DailyPublishedAggregate> days = new ArrayList<>();
        long left = activePublishedHours;
        for (int day = 1; day <= 31; day++) {
            LocalDate date = LocalDate.of(2026, 7, day);
            long hours = date.isBefore(EXIT) ? Math.min(24, left) : 24;
            if (date.isBefore(EXIT)) {
                left -= hours;
            }
            if (hours > 0) {
                days.add(new DailyPublishedAggregate(date, 1, 0.5, 0.25, hours, hours, "Real"));
            }
        }
        when(repository.aggregateByLocalDay(eq(List.of(b)), eq(midnight(LocalDate.of(2026, 7, 1))),
                eq(midnight(LocalDate.of(2026, 8, 1))), eq(ZONE))).thenReturn(Map.of(b.getCode(), days));
    }

    private Optional<YearMonth> resolve() {
        SupplyActivity always = SupplyActivity.of(List.of(), WINDOW_START, WINDOW_END, ZONE);
        SupplyActivity outSinceExit = SupplyActivity.of(List.of(new SupplyOutPeriod(EXIT, null)), WINDOW_START,
                WINDOW_END, ZONE);
        return resolver.resolveLatestPublishedMonth(List.of(a, b),
                Map.of(SupplyId.of(a.getId()), always, SupplyId.of(b.getId()), outSinceExit), ZONE);
    }

    private static RecordedConsumptionPeriod period(String first, String last) {
        return new RecordedConsumptionPeriod(Instant.parse(first), Instant.parse(last));
    }

    private static Instant midnight(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }
}
