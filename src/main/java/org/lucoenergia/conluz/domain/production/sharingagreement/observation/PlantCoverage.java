package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.lucoenergia.conluz.domain.production.plant.energy.PlantDailyEnergy;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The hours the plant supply's records cover per local day, for coverage only: whether a month is complete and
 * how many hours the plant misses (OBS-001, OBS-020).
 *
 * <p>Each day counts the records of its source of G ({@code PlantEnergySources}). The cutover day, whose G is
 * read from production alone, also counts its legacy surplus records before the first production record: the
 * Datadis sync zeroes the surplus from that record on, so the two never cover the same hour, and together they
 * are what the distributor published for that day. Its G, and so whether it is plant-valid, still rests on
 * production alone.</p>
 */
public final class PlantCoverage {

    private PlantCoverage() {
    }

    /**
     * @param days                      the plant supply's days, each from its source of G
     * @param cutover                   the local day of the first production record, or empty when there is none
     * @param legacyHoursBeforeCutover  the hours of the cutover day covered by a legacy surplus record before the
     *                                  first production record; 0 when there is no cutover
     */
    public static Map<LocalDate, Long> coveredHours(List<PlantDailyEnergy> days, Optional<LocalDate> cutover,
                                                    long legacyHoursBeforeCutover) {
        Map<LocalDate, Long> hours = new HashMap<>();
        days.forEach(day -> hours.merge(day.day(), day.hours(), Long::sum));
        cutover.filter(hours::containsKey)
                .ifPresent(day -> hours.merge(day, legacyHoursBeforeCutover, Long::sum));
        return hours;
    }
}
