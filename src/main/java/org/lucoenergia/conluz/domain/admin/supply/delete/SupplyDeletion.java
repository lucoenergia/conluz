package org.lucoenergia.conluz.domain.admin.supply.delete;

import java.util.Objects;

/**
 * A committed supply deletion, with the purge of its time series that followed it.
 */
public record SupplyDeletion(SupplyTimeSeriesPurge purge) {

    public SupplyDeletion {
        Objects.requireNonNull(purge);
    }
}
