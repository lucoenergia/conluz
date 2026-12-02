package org.lucoenergia.conluz.domain.admin.supply.delete;

import java.util.Objects;

/**
 * The purge of one time-series measurement of a deleted supply.
 *
 * @param measurement the measurement
 * @param source      the source it belongs to
 * @param failureType the simple name of the exception that made the purge fail, or {@code null} when it succeeded;
 *                    never its message, which may carry the supply's CUPS
 */
public record MeasurementPurge(String measurement, SupplyTimeSeriesSource source, String failureType) {

    public MeasurementPurge {
        Objects.requireNonNull(measurement);
        Objects.requireNonNull(source);
    }

    public static MeasurementPurge purged(String measurement, SupplyTimeSeriesSource source) {
        return new MeasurementPurge(measurement, source, null);
    }

    public static MeasurementPurge failed(String measurement, SupplyTimeSeriesSource source, String failureType) {
        return new MeasurementPurge(measurement, source, Objects.requireNonNull(failureType));
    }

    public boolean isFailed() {
        return failureType != null;
    }
}
