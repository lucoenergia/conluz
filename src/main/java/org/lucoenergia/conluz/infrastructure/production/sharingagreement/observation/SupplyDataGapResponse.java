package org.lucoenergia.conluz.infrastructure.production.sharingagreement.observation;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.production.sharingagreement.observation.SupplyDataGap;
import org.lucoenergia.conluz.infrastructure.shared.web.reference.SupplyReferenceResponse;

/**
 * An analysed supply whose published records miss hours of the analysed range.
 */
@Schema(requiredProperties = {"supply", "incompleteDays", "missingHours"})
public class SupplyDataGapResponse {

    @Schema(description = "The supply")
    private final SupplyReferenceResponse supply;

    @Schema(description = "Local days of the analysed range whose published records do not cover every expected " +
            "hour (23, 24 or 25), days without any record included, counted from the later of the range's first " +
            "day and the supply's first published record", example = "3")
    private final long incompleteDays;

    @Schema(description = "Expected hours of those days that no published record covers", example = "51")
    private final long missingHours;

    public SupplyDataGapResponse(SupplyDataGap gap) {
        this.supply = new SupplyReferenceResponse(gap.supply().id(), gap.supply().code(), gap.supply().name());
        this.incompleteDays = gap.gap().incompleteDays();
        this.missingHours = gap.gap().missingHours();
    }

    public SupplyReferenceResponse getSupply() {
        return supply;
    }

    public long getIncompleteDays() {
        return incompleteDays;
    }

    public long getMissingHours() {
        return missingHours;
    }
}
