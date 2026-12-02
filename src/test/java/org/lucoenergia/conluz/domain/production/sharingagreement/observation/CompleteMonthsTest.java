package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantDailyEnergy;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantEnergySource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CompleteMonthsTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    @Test
    @DisplayName("OBS-001 AC4 a month the plant covers and no consumer does cannot end the range: it ends with the previous one")
    void aMonthWithoutConsumerDataDoesNotEndTheRange() {
        HourlyCoverage plant = coverage("2026-09-01", everyHour("2026-09-01", "2026-11-30"));
        List<HourlyCoverage> consumers = List.of(
                coverage("2026-09-01", everyHour("2026-09-01", "2026-10-31")),
                coverage("2026-09-01", everyHour("2026-09-01", "2026-10-31")));

        assertThat(CompleteMonths.latest(plant, consumers, DECEMBER, MADRID)).contains(YearMonth.of(2026, 10));
    }

    @Test
    @DisplayName("OBS-001 AC5 one consumer covering every hour of a month is enough for it to end the range")
    void oneCompleteConsumerIsEnough() {
        HourlyCoverage plant = coverage("2026-09-01", everyHour("2026-09-01", "2026-11-30"));
        Map<LocalDate, Long> missingAnHour = everyHour("2026-09-01", "2026-11-30");
        missingAnHour.put(LocalDate.parse("2026-11-15"), 23L);
        List<HourlyCoverage> consumers = List.of(
                coverage("2026-09-01", missingAnHour),
                coverage("2026-09-01", everyHour("2026-09-01", "2026-11-30")),
                coverage("2026-09-01", everyHour("2026-09-01", "2026-10-31")));

        assertThat(CompleteMonths.latest(plant, consumers, DECEMBER, MADRID)).contains(YearMonth.of(2026, 11));
    }

    @Test
    @DisplayName("OBS-001 AC6 a plant missing one hour of the latest month falls back to the previous month that qualifies")
    void aPlantMissingAnHourFallsBack() {
        Map<LocalDate, Long> plantHours = everyHour("2026-09-01", "2026-11-30");
        plantHours.put(LocalDate.parse("2026-11-20"), 23L);
        plantHours.put(LocalDate.parse("2026-10-05"), 23L);
        List<HourlyCoverage> consumers = List.of(
                coverage("2026-09-01", everyHour("2026-09-01", "2026-11-30")),
                coverage("2026-09-01", everyHour("2026-09-01", "2026-11-30")));

        assertThat(CompleteMonths.latest(coverage("2026-09-01", plantHours), consumers, DECEMBER, MADRID))
                .contains(YearMonth.of(2026, 9));
    }

    @Test
    @DisplayName("OBS-006 AC6 a plant none of whose 24 candidate months qualifies has no complete month")
    void noQualifyingMonthGivesNone() {
        // November 2024 is 25 months before December 2026, outside the 24 candidates.
        Map<LocalDate, Long> plantHours = everyHour("2024-11-01", "2026-11-30");
        for (LocalDate day = LocalDate.parse("2024-12-01"); !day.isAfter(LocalDate.parse("2026-11-30"));
             day = day.plusMonths(1)) {
            plantHours.put(day, 20L);
        }
        List<HourlyCoverage> consumers = List.of(
                coverage("2024-11-01", everyHour("2024-11-01", "2026-11-30")),
                coverage("2024-11-01", everyHour("2024-11-01", "2026-11-30")));

        assertThat(CompleteMonths.latest(coverage("2024-11-01", plantHours), consumers, DECEMBER, MADRID)).isEmpty();
    }

    @Test
    @DisplayName("OBS-001 a consumer first published in the middle of a month covers it from its first record")
    void aConsumerFirstPublishedMidMonthCountsFromItsFirstRecord() {
        HourlyCoverage plant = coverage("2026-09-01", everyHour("2026-09-01", "2026-11-30"));
        // First record on 10 November at 13:00 local time.
        Map<LocalDate, Long> hours = everyHour("2026-11-11", "2026-11-30");
        hours.put(LocalDate.parse("2026-11-10"), 11L);
        List<HourlyCoverage> consumers = List.of(
                new HourlyCoverage(Instant.parse("2026-11-10T12:00:00Z"), hours),
                coverage("2026-09-01", everyHour("2026-09-01", "2026-09-30")));

        assertThat(CompleteMonths.latest(plant, consumers, DECEMBER, MADRID)).contains(YearMonth.of(2026, 11));
    }

    @Test
    @DisplayName("OBS-001 a month whose cutover day splits at 13:00 between legacy surplus and production is complete")
    void aCutoverMonthIsComplete() {
        LocalDate cutover = LocalDate.parse("2026-11-10");
        List<PlantDailyEnergy> days = new ArrayList<>();
        for (LocalDate day = LocalDate.parse("2026-11-01"); !day.isAfter(LocalDate.parse("2026-11-30"));
             day = day.plusDays(1)) {
            long hours = day.equals(cutover) ? 11 : 24;
            days.add(new PlantDailyEnergy(day, 100, hours, day.isBefore(cutover)
                    ? PlantEnergySource.LEGACY_SURPLUS : PlantEnergySource.PRODUCTION));
        }
        HourlyCoverage plant = coverage("2026-11-01", PlantCoverage.coveredHours(days, Optional.of(cutover), 13));
        List<HourlyCoverage> consumers = List.of(
                coverage("2026-11-01", everyHour("2026-11-01", "2026-11-30")),
                coverage("2026-11-01", everyHour("2026-11-01", "2026-11-15")));

        assertThat(CompleteMonths.latest(plant, consumers, DECEMBER, MADRID)).contains(YearMonth.of(2026, 11));
        assertThat(CompleteMonths.latest(coverage("2026-11-01",
                PlantCoverage.coveredHours(days, Optional.of(cutover), 0)), consumers, DECEMBER, MADRID)).isEmpty();
    }

    private static HourlyCoverage coverage(String firstDay, Map<LocalDate, Long> hours) {
        return new HourlyCoverage(LocalDate.parse(firstDay).atStartOfDay(MADRID).toInstant(), hours);
    }

    private static Map<LocalDate, Long> everyHour(String first, String last) {
        Map<LocalDate, Long> hours = new HashMap<>();
        for (LocalDate day = LocalDate.parse(first); !day.isAfter(LocalDate.parse(last)); day = day.plusDays(1)) {
            hours.put(day, ObservationFixture.hoursOf(day));
        }
        return hours;
    }
}
