package org.lucoenergia.conluz.infrastructure.production.sharingagreement.observation;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.production.sharingagreement.observation.DataGap;

/**
 * How much of the analysed range a supply's records miss.
 */
@Schema(requiredProperties = {"incompleteDays", "missingHours"})
public class DataGapResponse {

    @Schema(description = "Local days of the analysed range whose records do not cover every expected hour (23, 24 " +
            "or 25), days without any record included, counted from the later of the range's first day and the " +
            "supply's first record", example = "3")
    private final long incompleteDays;

    @Schema(description = "Expected hours of those days that no record covers", example = "51")
    private final long missingHours;

    public DataGapResponse(DataGap gap) {
        this.incompleteDays = gap.incompleteDays();
        this.missingHours = gap.missingHours();
    }

    public long getIncompleteDays() {
        return incompleteDays;
    }

    public long getMissingHours() {
        return missingHours;
    }
}
