package org.lucoenergia.conluz.domain.consumption.datadis.metrics;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MonthlyPublishedAggregateTest {

    private static final YearMonth JUNE = YearMonth.of(2026, 6);
    private static final YearMonth JULY = YearMonth.of(2026, 7);

    @Test
    void theDaysOfEachMonthAreAddedUpAndTheLastObtainMethodIsKept() {
        Map<YearMonth, MonthlyPublishedAggregate> months = MonthlyPublishedAggregate.foldIntoMonths(List.of(
                new DailyPublishedAggregate(LocalDate.of(2026, 6, 1), 1d, 2d, 3d, 24, 24, "Real"),
                new DailyPublishedAggregate(LocalDate.of(2026, 6, 30), 10d, 20d, 30d, 20, 20, "Estimated"),
                new DailyPublishedAggregate(LocalDate.of(2026, 7, 1), 5d, 0d, 1d, 0, 0, null)));

        assertEquals(List.of(JUNE, JULY), List.copyOf(months.keySet()));
        assertEquals(new MonthlyPublishedAggregate(JUNE, 11d, 22d, 33d, 44, "Estimated"), months.get(JUNE));
        assertEquals(new MonthlyPublishedAggregate(JULY, 5d, 0d, 1d, 0, null), months.get(JULY));
    }

    @Test
    void aDayWithoutObtainMethodDoesNotEraseAnEarlierOne() {
        Map<YearMonth, MonthlyPublishedAggregate> months = MonthlyPublishedAggregate.foldIntoMonths(List.of(
                new DailyPublishedAggregate(LocalDate.of(2026, 6, 1), 1d, 1d, 0d, 24, 24, "Real"),
                new DailyPublishedAggregate(LocalDate.of(2026, 6, 2), 1d, 1d, 0d, 24, 24, null)));

        assertEquals("Real", months.get(JUNE).obtainMethod());
    }

    @Test
    void ENM_001_aMonthAtExactlyNinetyPercentOfItsHoursIsPublishedAndOneHourLessIsNot() {
        // June has 720 hours; 90 % of them is 648.
        assertTrue(month(JUNE, 648).isPublishedOver(720));
        assertFalse(month(JUNE, 647).isPublishedOver(720));
    }

    @Test
    void theThresholdCountsOnlyThePossibleHoursGiven() {
        // 240 possible hours, such as June's hours up to 11 June: 90 % of them is 216.
        assertTrue(month(JUNE, 216).isPublishedOver(240));
        assertFalse(month(JUNE, 215).isPublishedOver(240));
    }

    @Test
    void aMonthWithoutPublishedHoursIsNeverPublished() {
        assertFalse(month(JUNE, 0).isPublishedOver(720));
    }

    private static MonthlyPublishedAggregate month(YearMonth month, long publishedHours) {
        return new MonthlyPublishedAggregate(month, 1d, 1d, 1d, publishedHours, "Real");
    }
}
