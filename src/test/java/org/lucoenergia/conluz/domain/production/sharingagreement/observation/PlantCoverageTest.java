package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantDailyEnergy;
import org.lucoenergia.conluz.domain.production.plant.energy.PlantEnergySource;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PlantCoverageTest {

    private static final LocalDate BEFORE = LocalDate.parse("2024-11-30");
    private static final LocalDate CUTOVER = LocalDate.parse("2024-12-01");
    private static final LocalDate AFTER = LocalDate.parse("2024-12-02");

    /**
     * Production starts at 13:00: the cutover day's G holds 11 production hours, and its 13 legacy surplus hours
     * before them complete the day.
     */
    @Test
    @DisplayName("OBS-001 a cutover day split at 13:00 covers the legacy hours before the first production record and the production hours after it")
    void aCutoverDaySplitAt13CountsAsComplete() {
        List<PlantDailyEnergy> days = List.of(
                new PlantDailyEnergy(BEFORE, 100, 24, PlantEnergySource.LEGACY_SURPLUS),
                new PlantDailyEnergy(CUTOVER, 40, 11, PlantEnergySource.PRODUCTION),
                new PlantDailyEnergy(AFTER, 100, 24, PlantEnergySource.PRODUCTION));

        assertThat(PlantCoverage.coveredHours(days, Optional.of(CUTOVER), 13))
                .isEqualTo(Map.of(BEFORE, 24L, CUTOVER, 24L, AFTER, 24L));
    }

    @Test
    @DisplayName("OBS-001 without a cutover every day covers the hours of its own source only")
    void withoutACutoverEachDayKeepsItsHours() {
        List<PlantDailyEnergy> days = List.of(
                new PlantDailyEnergy(BEFORE, 100, 23, PlantEnergySource.LEGACY_SURPLUS),
                new PlantDailyEnergy(CUTOVER, 100, 20, PlantEnergySource.LEGACY_SURPLUS));

        assertThat(PlantCoverage.coveredHours(days, Optional.empty(), 0))
                .isEqualTo(Map.of(BEFORE, 23L, CUTOVER, 20L));
    }
}
