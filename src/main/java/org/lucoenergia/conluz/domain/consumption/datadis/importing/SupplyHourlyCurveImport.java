package org.lucoenergia.conluz.domain.consumption.datadis.importing;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * What an hourly curve import stored for a supply.
 *
 * @param startDate local midnight starting the file's first day, inclusive
 * @param endDate   local midnight ending the file's last day, exclusive (EPR-001). The days in between need not all be
 *                  in the file, so the period can hold more hours than were stored
 * @param hours     the number of hours stored
 */
public record SupplyHourlyCurveImport(OffsetDateTime startDate, OffsetDateTime endDate, int hours) {

    public SupplyHourlyCurveImport {
        Objects.requireNonNull(startDate);
        Objects.requireNonNull(endDate);
    }
}
