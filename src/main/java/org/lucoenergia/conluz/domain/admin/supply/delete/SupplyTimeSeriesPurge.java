package org.lucoenergia.conluz.domain.admin.supply.delete;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The result of purging a deleted supply's time series (SUP-023).
 *
 * @param outcome       how the purge ended
 * @param failedSources the sources with a measurement that could not be purged, in declaration order; empty when none
 */
public record SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome outcome, List<SupplyTimeSeriesSource> failedSources) {

    public SupplyTimeSeriesPurge {
        Objects.requireNonNull(outcome);
        failedSources = List.copyOf(failedSources);
    }

    /**
     * @param dueSources    the sources that had something to purge: a source whose tag values another supply still
     *                      uses, or the Shelly source of a supply without a prefix, is not due
     * @param failedSources the due sources with at least one measurement that failed
     */
    public static SupplyTimeSeriesPurge of(Set<SupplyTimeSeriesSource> dueSources,
                                           Set<SupplyTimeSeriesSource> failedSources) {
        if (!dueSources.containsAll(failedSources)) {
            throw new IllegalArgumentException("A source that was not due cannot have failed");
        }
        List<SupplyTimeSeriesSource> failed = failedSources.isEmpty()
                ? List.of() : List.copyOf(EnumSet.copyOf(failedSources));
        if (failed.isEmpty()) {
            return new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.COMPLETE, failed);
        }
        if (failedSources.containsAll(dueSources)) {
            return new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.FAILED, failed);
        }
        return new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.PARTIAL, failed);
    }
}
