package org.lucoenergia.conluz.infrastructure.admin.supply.consumption;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.SupplyHourlyCurveImport;

import java.time.OffsetDateTime;

/**
 * What an hourly curve import stored: the period from the file's first day to its last, half-open (EPR-001), and the
 * number of hours stored. The file's days need not be consecutive, so the period can hold days the file did not
 * have, and more hours than were stored.
 */
@Schema(description = "What the import stored.", requiredProperties = {"startDate", "endDate", "hours"})
public class ImportSupplyHourlyCurveResponse {

    @Schema(description = "Local midnight starting the file's first day, inclusive.",
            example = "2026-10-01T00:00:00+02:00")
    private final OffsetDateTime startDate;

    @Schema(description = "Local midnight ending the file's last day, exclusive: the period is half-open. The file's "
            + "days need not be consecutive, so the period can include days the file did not have.",
            example = "2026-11-01T00:00:00+01:00")
    private final OffsetDateTime endDate;

    @Schema(description = "The number of hours stored: one per row of the file. Lower than the hours of the period "
            + "when the file skips days.", example = "745")
    private final int hours;

    public ImportSupplyHourlyCurveResponse(SupplyHourlyCurveImport stored) {
        this.startDate = stored.startDate();
        this.endDate = stored.endDate();
        this.hours = stored.hours();
    }

    public OffsetDateTime getStartDate() {
        return startDate;
    }

    public OffsetDateTime getEndDate() {
        return endDate;
    }

    public int getHours() {
        return hours;
    }
}
