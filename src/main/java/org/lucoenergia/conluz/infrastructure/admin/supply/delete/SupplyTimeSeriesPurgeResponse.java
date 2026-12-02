package org.lucoenergia.conluz.infrastructure.admin.supply.delete;

import io.swagger.v3.oas.annotations.media.Schema;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesPurge;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesPurgeOutcome;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource;

import java.util.List;

@Schema(description = "The purge of a deleted supply's measurements, by data source.",
        requiredProperties = {"outcome", "failedSources"})
public class SupplyTimeSeriesPurgeResponse {

    @Schema(description = "COMPLETE if nothing that had to be purged remains, including when every measurement is "
            + "also used by another supply and so was kept, or the supply had no Shelly device. PARTIAL if some data "
            + "sources could not be purged and at least one was. FAILED if every data source that had something to "
            + "purge could not be purged. After PARTIAL or FAILED, the platform operator has to remove what remains.")
    private final SupplyTimeSeriesPurgeOutcome outcome;
    @Schema(description = "The data sources with measurements that could not be purged, in this order: "
            + "DATADIS_CONSUMPTION, DATADIS_PRODUCTION, SHELLY. Empty when the outcome is COMPLETE.")
    private final List<SupplyTimeSeriesSource> failedSources;

    public SupplyTimeSeriesPurgeResponse(SupplyTimeSeriesPurge purge) {
        this.outcome = purge.outcome();
        this.failedSources = purge.failedSources();
    }

    public SupplyTimeSeriesPurgeOutcome getOutcome() {
        return outcome;
    }

    public List<SupplyTimeSeriesSource> getFailedSources() {
        return failedSources;
    }
}
