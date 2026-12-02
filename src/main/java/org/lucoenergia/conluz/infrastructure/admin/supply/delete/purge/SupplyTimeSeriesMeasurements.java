package org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge;

import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource;
import org.lucoenergia.conluz.infrastructure.consumption.shelly.ShellyConsumptionPoint;
import org.lucoenergia.conluz.infrastructure.consumption.shelly.ShellyInstantConsumptionPoint;
import org.lucoenergia.conluz.infrastructure.datadis.config.DatadisConfigEntity;
import org.lucoenergia.conluz.infrastructure.production.datadis.DatadisProductionMeasurements;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Every time-series measurement keyed by supply, by source: the measurements a deleted supply's points are purged
 * from (SUP-001). A new measurement keyed by supply MUST be added here, or a deletion leaves its points orphaned
 * (ADR-0008).
 */
public final class SupplyTimeSeriesMeasurements {

    /**
     * The tag the Datadis measurements are keyed by: the supply's code.
     */
    public static final String CUPS_TAG = "cups";
    /**
     * The tag the Shelly measurements are keyed by: the supply's Shelly MQTT prefix.
     */
    public static final String PREFIX_TAG = ShellyConsumptionPoint.PREFIX;

    public static final Map<SupplyTimeSeriesSource, List<String>> BY_SOURCE = bySource();

    private SupplyTimeSeriesMeasurements() {
    }

    private static Map<SupplyTimeSeriesSource, List<String>> bySource() {
        Map<SupplyTimeSeriesSource, List<String>> measurements = new EnumMap<>(SupplyTimeSeriesSource.class);
        measurements.put(SupplyTimeSeriesSource.DATADIS_CONSUMPTION, List.of(
                DatadisConfigEntity.CONSUMPTION_KWH_MEASUREMENT,
                DatadisConfigEntity.CONSUMPTION_KWH_MONTH_MEASUREMENT,
                DatadisConfigEntity.CONSUMPTION_KWH_YEAR_MEASUREMENT));
        measurements.put(SupplyTimeSeriesSource.DATADIS_PRODUCTION, List.of(
                DatadisProductionMeasurements.PRODUCTION_KWH_MEASUREMENT,
                DatadisProductionMeasurements.PRODUCTION_KWH_MONTH_MEASUREMENT,
                DatadisProductionMeasurements.PRODUCTION_KWH_YEAR_MEASUREMENT));
        measurements.put(SupplyTimeSeriesSource.SHELLY, List.of(
                ShellyInstantConsumptionPoint.MEASUREMENT,
                ShellyConsumptionPoint.MEASUREMENT));
        return Map.copyOf(measurements);
    }
}
