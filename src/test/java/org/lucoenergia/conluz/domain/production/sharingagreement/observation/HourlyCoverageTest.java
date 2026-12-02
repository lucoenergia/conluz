package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HourlyCoverageTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    @Test
    @DisplayName("OBS-001 a month is covered when its records hold every hour from the later of its start and the first record")
    void aMonthIsCoveredFromItsFirstRecord() {
        // First record on 10 October 2026 at 13:00 local time: 11 hours that day, then every hour to the end.
        Instant firstRecord = Instant.parse("2026-10-10T11:00:00Z");
        Map<LocalDate, Long> hours = everyHour("2026-10-11", "2026-10-31");
        hours.put(LocalDate.parse("2026-10-10"), 11L);

        assertThat(new HourlyCoverage(firstRecord, hours).coversMonth(YearMonth.of(2026, 10), MADRID)).isTrue();

        hours.put(LocalDate.parse("2026-10-10"), 10L);
        assertThat(new HourlyCoverage(firstRecord, hours).coversMonth(YearMonth.of(2026, 10), MADRID)).isFalse();
    }

    @Test
    @DisplayName("OBS-001 a month that ends before the first record is not covered")
    void aMonthBeforeTheFirstRecordIsNotCovered() {
        HourlyCoverage coverage = new HourlyCoverage(midnight("2026-10-01"), everyHour("2026-10-01", "2026-10-31"));

        assertThat(coverage.coversMonth(YearMonth.of(2026, 9), MADRID)).isFalse();
        assertThat(coverage.coversMonth(YearMonth.of(2026, 10), MADRID)).isTrue();
    }

    @Test
    @DisplayName("OBS-020 the missing hours of a day are its expected hours from the first record less those held")
    void missingHoursCountFromTheFirstRecord() {
        Instant firstRecord = Instant.parse("2026-10-10T11:00:00Z");
        HourlyCoverage coverage = new HourlyCoverage(firstRecord, Map.of(LocalDate.parse("2026-10-10"), 11L,
                LocalDate.parse("2026-10-25"), 23L));

        assertThat(coverage.missingHours(LocalDate.parse("2026-10-09"), MADRID)).isZero();
        assertThat(coverage.missingHours(LocalDate.parse("2026-10-10"), MADRID)).isZero();
        // 25 October 2026 is a 25-hour day.
        assertThat(coverage.missingHours(LocalDate.parse("2026-10-25"), MADRID)).isEqualTo(2);
        assertThat(coverage.missingHours(LocalDate.parse("2026-10-26"), MADRID)).isEqualTo(24);
    }

    private static Map<LocalDate, Long> everyHour(String first, String last) {
        Map<LocalDate, Long> hours = new HashMap<>();
        for (LocalDate day = LocalDate.parse(first); !day.isAfter(LocalDate.parse(last)); day = day.plusDays(1)) {
            hours.put(day, ObservationFixture.hoursOf(day));
        }
        return hours;
    }

    private static Instant midnight(String day) {
        return LocalDate.parse(day).atStartOfDay(MADRID).toInstant();
    }
}
