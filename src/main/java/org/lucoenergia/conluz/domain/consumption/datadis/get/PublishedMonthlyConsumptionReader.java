package org.lucoenergia.conluz.domain.consumption.datadis.get;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyActivity;
import org.lucoenergia.conluz.domain.consumption.EnergyMetricsPeriod;
import org.lucoenergia.conluz.domain.consumption.SupplyConsumptionBucket;
import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the monthly consumption buckets of supplies from their hourly records, keeping only the
 * months in which each supply's self-consumption is published.
 */
public interface PublishedMonthlyConsumptionReader {

    /**
     * Every month whose local midnight on day 1, in {@code zone}, falls inside {@code period}, for each
     * supply that has data in it: its records carrying self-consumption reach the publication threshold
     * of its hours in the month inside the period. Each bucket totals the supply's records of the month
     * inside the period and is priced over those hours; it is labelled with the month's first day at
     * midnight.
     *
     * <p>Each supply counts only while it is in its community (ENM-010): its records in out days are
     * ignored, its hours in a month are its active hours there, and a month without an active hour has no
     * bucket. Out periods start and end at local midnight, so a day is wholly active or wholly out.
     *
     * <p>Every supply's records are read in a single query, however many supplies and months there
     * are.
     *
     * @param activities the activity of every supply over a range holding the period
     * @return the buckets of each supply, keyed by supply id, in chronological order; a supply without
     * any published month is absent
     */
    Map<UUID, List<SupplyConsumptionBucket>> getPublishedMonths(List<Supply> supplies, EnergyMetricsPeriod period,
                                                                ZoneId zone, Map<SupplyId, SupplyActivity> activities);
}
