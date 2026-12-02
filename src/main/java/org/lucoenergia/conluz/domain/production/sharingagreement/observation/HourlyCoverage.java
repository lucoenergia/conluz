package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Map;

/**
 * The hours a supply's records cover per local day, from its first record on: a consumer supply's published
 * records, or the plant supply's records in each day's source of G (OBS-001).
 *
 * @param firstRecord the instant of the supply's first record; no hour before it is expected
 * @param hoursByDay  the number of records per local day; a day absent holds none
 */
public record HourlyCoverage(Instant firstRecord, Map<LocalDate, Long> hoursByDay) {

    /**
     * Whether the records cover every hour of {@code month} expected from the later of its first hour and the
     * first record. A month that ends before the first record expects nothing, and is not covered.
     */
    public boolean coversMonth(YearMonth month, ZoneId zone) {
        long expected = expectedHours(EnergyMetricsPeriod.ofMonth(month, zone));
        if (expected <= 0) {
            return false;
        }
        long held = 0;
        for (LocalDate day = month.atDay(1); !day.isAfter(month.atEndOfMonth()); day = day.plusDays(1)) {
            held += hours(day);
        }
        return held >= expected;
    }

    /**
     * The hours of {@code day} the records miss: those expected from the later of its first hour and the first
     * record (23, 24 or 25 for a whole local day), less those held; 0 when every one is held.
     */
    long missingHours(LocalDate day, ZoneId zone) {
        return Math.max(0, expectedHours(EnergyMetricsPeriod.ofDay(day, zone)) - hours(day));
    }

    private long hours(LocalDate day) {
        return hoursByDay.getOrDefault(day, 0L);
    }

    /**
     * The hours of {@code bucket} from the later of its start and the first record, counted on the instant line
     * so a daylight saving change counts one hour less or more; 0 when the bucket ends before the first record.
     */
    private long expectedHours(EnergyMetricsPeriod bucket) {
        if (!firstRecord.isBefore(bucket.getEndDate().toInstant())) {
            return 0;
        }
        return new EnergyMetricsPeriod(firstRecord.atOffset(bucket.getEndDate().getOffset()), bucket.getEndDate())
                .hoursOverlapping(bucket);
    }
}
