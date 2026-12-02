package org.lucoenergia.conluz.infrastructure.admin.supply.delete;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyDeletion;

@Schema(description = "A committed supply deletion, with the purge of its time series that followed it.",
        requiredProperties = {"purge"})
public class SupplyDeletionResponse {

    @Schema(description = "How the purge of the supply's measurements ended. The supply is deleted whatever it says.")
    private final SupplyTimeSeriesPurgeResponse purge;

    public SupplyDeletionResponse(SupplyDeletion deletion) {
        this.purge = new SupplyTimeSeriesPurgeResponse(deletion.purge());
    }

    public SupplyTimeSeriesPurgeResponse getPurge() {
        return purge;
    }
}
