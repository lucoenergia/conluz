package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantDailyEnergy;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantEnergySource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ValidDayFilterTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate FROM = LocalDate.parse("2023-06-01");
    private static final LocalDate TO = LocalDate.parse("2026-10-31");

    // A 100 kWp plant needs 50 kWh a day.
    private final ValidDayFilter filter = new ValidDayFilter(MADRID, 100);

    @Test
    @DisplayName("OBS-001 a day is plant-valid from the legacy surplus or from production when its own source covers it")
    void aDayIsPlantValidFromEitherSource() {
        List<PlantDailyEnergy> days = List.of(
                day("2024-10-15", 140, 24, PlantEnergySource.LEGACY_SURPLUS),
                day("2025-01-15", 60, 24, PlantEnergySource.PRODUCTION));

        assertEquals(Map.of(LocalDate.parse("2024-10-15"), 140.0, LocalDate.parse("2025-01-15"), 60.0),
                filter.plantValidDays(days, FROM, TO));
    }

    @Test
    @DisplayName("OBS-001 a day whose own source misses one expected hour is not plant-valid")
    void aDayMissingOneHourIsNotPlantValid() {
        List<PlantDailyEnergy> days = List.of(
                day("2024-10-15", 140, 23, PlantEnergySource.LEGACY_SURPLUS),
                day("2024-10-16", 140, 24, PlantEnergySource.LEGACY_SURPLUS),
                day("2024-12-01", 140, 23, PlantEnergySource.PRODUCTION),
                day("2024-12-02", 140, 24, PlantEnergySource.PRODUCTION));

        assertEquals(Map.of(LocalDate.parse("2024-10-16"), 140.0, LocalDate.parse("2024-12-02"), 140.0),
                filter.plantValidDays(days, FROM, TO));
    }

    @Test
    @DisplayName("OBS-001 a covered day producing less than max(0.5 kWh × kWp, 12 kWh) is not plant-valid")
    void aDayBelowTheProductionFloorIsNotPlantValid() {
        List<PlantDailyEnergy> days = List.of(
                day("2024-10-15", 49.9, 24, PlantEnergySource.LEGACY_SURPLUS),
                day("2025-01-15", 49.9, 24, PlantEnergySource.PRODUCTION));

        assertEquals(Map.of(), filter.plantValidDays(days, FROM, TO));
    }

    @Test
    @DisplayName("OBS-001 AC1 a supply day published for 23 of its 24 hours is not valid on a complete plant day")
    void aSupplyDayMissingOneHourIsNotValid() {
        NavigableMap<LocalDate, Double> plantValid = filter.plantValidDays(List.of(
                day("2024-10-15", 140, 24, PlantEnergySource.PRODUCTION),
                day("2024-10-16", 140, 24, PlantEnergySource.PRODUCTION)), FROM, TO);

        List<ValidDay> valid = filter.supplyValidDays(plantValid, List.of(
                new SupplyDailyEnergy(LocalDate.parse("2024-10-15"), 14, 23),
                new SupplyDailyEnergy(LocalDate.parse("2024-10-16"), 14, 24)));

        assertEquals(List.of(LocalDate.parse("2024-10-16")), valid.stream().map(ValidDay::day).toList());
    }

    /**
     * 31 March 2024 and 30 March 2025 last 23 hours in Madrid; 27 October 2024 and 26 October 2025, 25.
     */
    @Test
    @DisplayName("OBS-001 AC3 the 23-hour and 25-hour daylight saving days are valid with every hour, and not with one fewer")
    void daylightSavingDaysNeedEveryHour() {
        NavigableMap<LocalDate, Double> plantValid = filter.plantValidDays(List.of(
                day("2024-03-31", 140, 23, PlantEnergySource.LEGACY_SURPLUS),
                day("2024-10-27", 140, 25, PlantEnergySource.LEGACY_SURPLUS),
                day("2025-03-30", 140, 22, PlantEnergySource.PRODUCTION),
                day("2025-10-26", 140, 24, PlantEnergySource.PRODUCTION),
                day("2026-03-29", 140, 23, PlantEnergySource.PRODUCTION),
                day("2026-10-25", 140, 25, PlantEnergySource.PRODUCTION)), FROM, TO);

        assertEquals(List.of(LocalDate.parse("2024-03-31"), LocalDate.parse("2024-10-27"),
                LocalDate.parse("2026-03-29"), LocalDate.parse("2026-10-25")), List.copyOf(plantValid.keySet()));

        List<ValidDay> valid = filter.supplyValidDays(plantValid, List.of(
                new SupplyDailyEnergy(LocalDate.parse("2024-03-31"), 14, 23),
                new SupplyDailyEnergy(LocalDate.parse("2024-10-27"), 14, 25),
                new SupplyDailyEnergy(LocalDate.parse("2026-03-29"), 14, 22),
                new SupplyDailyEnergy(LocalDate.parse("2026-10-25"), 14, 24)));

        assertEquals(List.of(LocalDate.parse("2024-03-31"), LocalDate.parse("2024-10-27")),
                valid.stream().map(ValidDay::day).toList());
    }

    private static PlantDailyEnergy day(String day, double kWh, long hours, PlantEnergySource source) {
        return new PlantDailyEnergy(LocalDate.parse(day), kWh, hours, source);
    }
}
