package org.lucoenergia.conluz.domain.admin.supply.delete;

import java.util.List;
import java.util.Set;

public interface PurgeSupplyTimeSeriesRepository {

    /**
     * Deletes the supply's points from every measurement of the given sources, each measurement by its own statement:
     * <ul>
     *     <li>Datadis sources: under every form of its code, case-insensitively: the code itself and, when it is a
     *     CUPS, its {@link SupplySeriesKeys#cupsRoot() root} and the root followed by any two characters;</li>
     *     <li>{@link SupplyTimeSeriesSource#SHELLY}: under its prefix, exactly. The keys must carry one.</li>
     * </ul>
     * A failure is caught per measurement and reported, never thrown, and nothing is retried.
     *
     * @return one entry per measurement of the given sources
     */
    List<MeasurementPurge> purge(SupplySeriesKeys keys, Set<SupplyTimeSeriesSource> sources);
}
