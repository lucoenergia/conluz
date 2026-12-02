package org.lucoenergia.conluz.domain.admin.supply.delete;

/**
 * How the purge of a deleted supply's time series ended (SUP-023).
 */
public enum SupplyTimeSeriesPurgeOutcome {
    /**
     * No source failed: nothing that had to be purged remains.
     */
    COMPLETE,
    /**
     * Some sources failed and at least one was purged.
     */
    PARTIAL,
    /**
     * Every source that had something to purge failed.
     */
    FAILED
}
