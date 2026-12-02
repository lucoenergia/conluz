package org.lucoenergia.conluz.domain.admin.supply.delete;

/**
 * A source of a supply's time series, as reported to the community admin when its purge fails.
 */
public enum SupplyTimeSeriesSource {
    DATADIS_CONSUMPTION,
    DATADIS_PRODUCTION,
    SHELLY
}
