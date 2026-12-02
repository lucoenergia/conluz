package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Counts the incomplete days and missing hours of each supply over the analysed range (OBS-020), so an admin can
 * see which supplies lack data before reading the share without data.
 *
 * <p>Days are counted from the later of the range's first day and the supply's first record: no hour is expected
 * before it. A supply without any record misses every hour of the range. It reads the input alone, and nothing
 * else of the observation reads what it counts.</p>
 */
final class DataGapCounter {

    private static final Comparator<SupplyDataGap> ORDER = Comparator
            .comparingLong((SupplyDataGap gap) -> gap.gap().missingHours()).reversed()
            .thenComparing(gap -> gap.supply().code())
            .thenComparing(gap -> gap.supply().id());

    private final LocalDate from;
    private final LocalDate to;
    private final ZoneId zone;

    DataGapCounter(LocalDate from, LocalDate to, ZoneId zone) {
        this.from = from;
        this.to = to;
        this.zone = zone;
    }

    /**
     * The supplies with at least one incomplete day, the most missing hours first, then by code.
     *
     * @param coverage each supply's published coverage, keyed by supply id; a supply without a published record
     *                 is absent
     */
    List<SupplyDataGap> supplies(List<ObservedSupply> supplies, Map<UUID, HourlyCoverage> coverage) {
        List<SupplyDataGap> gaps = new ArrayList<>();
        for (ObservedSupply supply : supplies) {
            HourlyCoverage supplyCoverage = coverage.get(supply.id());
            DataGap gap = supplyCoverage == null ? withoutRecord() : count(supplyCoverage);
            if (gap.incompleteDays() > 0) {
                gaps.add(new SupplyDataGap(supply, gap));
            }
        }
        gaps.sort(ORDER);
        return gaps;
    }

    /**
     * The days of the range, from the supply's first record, whose records miss an expected hour.
     */
    DataGap count(HourlyCoverage coverage) {
        LocalDate firstRecordDay = coverage.firstRecord().atZone(zone).toLocalDate();
        long days = 0;
        long hours = 0;
        for (LocalDate day = firstRecordDay.isAfter(from) ? firstRecordDay : from; !day.isAfter(to);
             day = day.plusDays(1)) {
            long missing = coverage.missingHours(day, zone);
            if (missing > 0) {
                days++;
                hours += missing;
            }
        }
        return new DataGap(days, hours);
    }

    /**
     * Every day of the range, with all its hours missing.
     */
    DataGap withoutRecord() {
        return count(new HourlyCoverage(from.atStartOfDay(zone).toInstant(), Map.of()));
    }
}
