package org.lucoenergia.conluz.infrastructure.production.sharingagreement.observation;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.production.sharingagreement.observation.UnallocatedSupplyShare;
import org.lucoenergia.conluz.infrastructure.shared.web.reference.SupplyReferenceResponse;

import java.math.BigDecimal;

/**
 * One supply's part in an agreement's unattributed production, over the same days and weights.
 */
@Schema(requiredProperties = {"supply", "registeredBeta", "shareWithoutData", "deviation", "daysWithoutData"})
public class UnallocatedSupplyResponse {

    @Schema(description = "The supply")
    private final SupplyReferenceResponse supply;

    @Schema(description = "Registered coefficient, on a 0-1 scale: the supply's row in the agreement, 0 when it " +
            "holds none. Rounded half-up to 6 decimals", example = "0.030763")
    private final BigDecimal registeredBeta;

    @Schema(description = "The registered coefficient times the plant's production on the days the supply has no " +
            "data, divided by the plant's production over the days the figures rest on, on a 0-1 scale",
            example = "0.0123")
    private final double shareWithoutData;

    @Schema(description = "What the supply received minus its registered coefficient times the plant's production, " +
            "on the days it has data, divided by the plant's production over the days the figures rest on, on a " +
            "0-1 scale. Positive when it received more than registered, negative when it received less",
            example = "-0.0042")
    private final double deviation;

    @Schema(description = "Number of the plant's valid days in the agreement's applied window on which the supply " +
            "has no data", example = "12")
    private final int daysWithoutData;

    public UnallocatedSupplyResponse(UnallocatedSupplyShare share) {
        this.supply = new SupplyReferenceResponse(share.supply().id(), share.supply().code(), share.supply().name());
        this.registeredBeta = share.registeredBeta();
        this.shareWithoutData = share.shareWithoutData();
        this.deviation = share.deviation();
        this.daysWithoutData = share.daysWithoutData();
    }

    public SupplyReferenceResponse getSupply() {
        return supply;
    }

    public BigDecimal getRegisteredBeta() {
        return registeredBeta;
    }

    public double getShareWithoutData() {
        return shareWithoutData;
    }

    public double getDeviation() {
        return deviation;
    }

    public int getDaysWithoutData() {
        return daysWithoutData;
    }
}
