package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantDailyEnergy;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantEnergySource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DataGapCounterTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate FROM = LocalDate.parse("2026-09-01");
    private static final LocalDate TO = LocalDate.parse("2026-09-30");

    private final DataGapCounter counter = new DataGapCounter(FROM, TO, MADRID);

    @Test
    @DisplayName("OBS-020 AC7 a supply missing 3 hours of one day and every hour of two others has 3 incomplete days and 51 missing hours")
    void threeDaysAndFiftyOneHours() {
        Map<LocalDate, Long> hours = everyHour(FROM, TO);
        hours.put(LocalDate.parse("2026-09-10"), 21L);
        hours.remove(LocalDate.parse("2026-09-11"));
        hours.remove(LocalDate.parse("2026-09-20"));

        assertThat(counter.count(coverage(FROM, hours))).isEqualTo(new DataGap(3, 51));
    }

    @Test
    @DisplayName("OBS-020 AC8 the days before a supply's first published record are not incomplete, and every day after its last one is")
    void daysCountFromTheFirstRecordToTheEndOfTheRange() {
        // Published from 11 September to 25 September: the 10 days before are not counted, the 5 after are.
        Map<LocalDate, Long> hours = everyHour(LocalDate.parse("2026-09-11"), LocalDate.parse("2026-09-25"));

        assertThat(counter.count(coverage(LocalDate.parse("2026-09-11"), hours))).isEqualTo(new DataGap(5, 120));
    }

    @Test
    @DisplayName("OBS-020 a supply first published at 13:00 is not charged the hours of that day before its first record")
    void theFirstDayCountsFromTheFirstRecord() {
        Map<LocalDate, Long> hours = everyHour(LocalDate.parse("2026-09-21"), TO);
        hours.put(LocalDate.parse("2026-09-20"), 11L);

        // 13:00 in Madrid on 20 September is 11:00 UTC.
        assertThat(counter.count(new HourlyCoverage(Instant.parse("2026-09-20T11:00:00Z"), hours)))
                .isEqualTo(new DataGap(0, 0));
    }

    @Test
    @DisplayName("OBS-020 AC8 a supply without any published record misses every hour of every day of the range")
    void aSupplyWithoutAnyRecordMissesEveryDay() {
        assertThat(counter.withoutRecord()).isEqualTo(new DataGap(30, 30 * 24));
    }

    /**
     * The range holds 25 October 2026, a 25-hour day.
     */
    @Test
    @DisplayName("OBS-020 AC9 only supplies with an incomplete day are listed, the most missing hours first, ties by CUPS")
    void onlyIncompleteSuppliesAreListedInOrder() {
        LocalDate from = LocalDate.parse("2026-10-20");
        LocalDate to = LocalDate.parse("2026-10-31");
        DataGapCounter october = new DataGapCounter(from, to, MADRID);
        ObservedSupply complete = supply("ES-A");
        ObservedSupply withoutRecord = supply("ES-B");
        ObservedSupply fourHoursShortC = supply("ES-C");
        ObservedSupply fourHoursShortD = supply("ES-D");
        ObservedSupply oneDayShort = supply("ES-E");
        Map<LocalDate, Long> shortByFour = everyHour(from, to);
        shortByFour.put(LocalDate.parse("2026-10-25"), 21L);
        Map<LocalDate, Long> shortByADay = everyHour(from, to);
        shortByADay.remove(LocalDate.parse("2026-10-21"));
        Map<UUID, HourlyCoverage> coverage = Map.of(
                complete.id(), coverage(from, everyHour(from, to)),
                fourHoursShortD.id(), coverage(from, shortByFour),
                fourHoursShortC.id(), coverage(from, shortByFour),
                oneDayShort.id(), coverage(from, shortByADay));

        List<SupplyDataGap> gaps = october.supplies(
                List.of(oneDayShort, fourHoursShortD, complete, withoutRecord, fourHoursShortC), coverage);

        assertThat(gaps).containsExactly(
                new SupplyDataGap(withoutRecord, new DataGap(12, 12 * 24 + 1)),
                new SupplyDataGap(oneDayShort, new DataGap(1, 24)),
                new SupplyDataGap(fourHoursShortC, new DataGap(1, 4)),
                new SupplyDataGap(fourHoursShortD, new DataGap(1, 4)));
    }

    @Test
    @DisplayName("OBS-020 AC10 the plant's gaps are counted on each day's source, its cutover day split at 13:00 missing no hour")
    void thePlantsGapsAreCountedOnItsSources() {
        LocalDate cutover = LocalDate.parse("2026-09-15");
        List<PlantDailyEnergy> days = new ArrayList<>();
        for (LocalDate day = FROM; !day.isAfter(TO); day = day.plusDays(1)) {
            if (day.equals(LocalDate.parse("2026-09-05"))) {
                days.add(new PlantDailyEnergy(day, 100, 22, PlantEnergySource.LEGACY_SURPLUS));
            } else if (day.equals(cutover)) {
                days.add(new PlantDailyEnergy(day, 40, 11, PlantEnergySource.PRODUCTION));
            } else if (!day.equals(LocalDate.parse("2026-09-25"))) {
                days.add(new PlantDailyEnergy(day, 100, 24, day.isBefore(cutover)
                        ? PlantEnergySource.LEGACY_SURPLUS : PlantEnergySource.PRODUCTION));
            }
        }

        DataGap gap = counter.count(coverage(FROM, PlantCoverage.coveredHours(days, Optional.of(cutover), 13)));

        assertThat(gap).isEqualTo(new DataGap(2, 2 + 24));
    }

    private static ObservedSupply supply(String code) {
        return new ObservedSupply(UUID.randomUUID(), code, code);
    }

    private static HourlyCoverage coverage(LocalDate firstDay, Map<LocalDate, Long> hours) {
        return new HourlyCoverage(firstDay.atStartOfDay(MADRID).toInstant(), hours);
    }

    private static Map<LocalDate, Long> everyHour(LocalDate first, LocalDate last) {
        Map<LocalDate, Long> hours = new HashMap<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            hours.put(day, ObservationFixture.hoursOf(day));
        }
        return hours;
    }
}
