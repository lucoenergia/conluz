package org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Point;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Writes one point under a tag value in every measurement keyed by supply, lists the tag values each measurement
 * still holds, and removes every value it wrote.
 *
 * <p>Points are written directly, not through the persistence repositories: the purge only looks at the series' tag,
 * and the monthly and yearly measurements have no repository that takes a point, only the aggregation jobs.</p>
 */
@Profile("test")
@Component
public class SupplyTimeSeriesInfluxFixture {

    private static final long TIME_MILLIS = 1_767_225_600_000L;

    private final InfluxDbConnectionManager influxDbConnectionManager;
    private final Set<String> writtenCups = new HashSet<>();
    private final Set<String> writtenPrefixes = new HashSet<>();

    public SupplyTimeSeriesInfluxFixture(InfluxDbConnectionManager influxDbConnectionManager) {
        this.influxDbConnectionManager = influxDbConnectionManager;
    }

    public List<String> datadisMeasurements() {
        return Stream.of(SupplyTimeSeriesSource.DATADIS_CONSUMPTION, SupplyTimeSeriesSource.DATADIS_PRODUCTION)
                .flatMap(source -> SupplyTimeSeriesMeasurements.BY_SOURCE.get(source).stream())
                .toList();
    }

    public List<String> shellyMeasurements() {
        return SupplyTimeSeriesMeasurements.BY_SOURCE.get(SupplyTimeSeriesSource.SHELLY);
    }

    /**
     * Writes a point under the {@code cups} value in each of the six Datadis measurements.
     */
    public void writeCupsEverywhere(String cups) {
        writtenCups.add(cups);
        datadisMeasurements().forEach(measurement -> write(measurement, SupplyTimeSeriesMeasurements.CUPS_TAG, cups));
    }

    /**
     * Writes a point under the {@code prefix} value in both Shelly measurements.
     */
    public void writePrefixEverywhere(String prefix) {
        writtenPrefixes.add(prefix);
        shellyMeasurements().forEach(measurement ->
                write(measurement, SupplyTimeSeriesMeasurements.PREFIX_TAG, prefix));
    }

    public Set<String> cupsValues(String measurement) {
        return tagValues(measurement, SupplyTimeSeriesMeasurements.CUPS_TAG);
    }

    public Set<String> prefixValues(String measurement) {
        return tagValues(measurement, SupplyTimeSeriesMeasurements.PREFIX_TAG);
    }

    /**
     * The values of the tag that still have a point in the measurement.
     */
    public Set<String> tagValues(String measurement, String tag) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            QueryResult result = connection.query(new Query(String.format(
                    "SHOW TAG VALUES FROM \"%s\" WITH KEY = \"%s\"", measurement, tag)));
            Set<String> values = new HashSet<>();
            result.getResults().stream()
                    .filter(r -> r.getSeries() != null)
                    .flatMap(r -> r.getSeries().stream())
                    .flatMap(series -> series.getValues().stream())
                    .forEach(row -> values.add((String) row.get(1)));
            return values;
        }
    }

    public void clearAll() {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            for (String cups : writtenCups) {
                datadisMeasurements().forEach(measurement -> drop(connection, measurement,
                        SupplyTimeSeriesMeasurements.CUPS_TAG, cups));
            }
            for (String prefix : writtenPrefixes) {
                shellyMeasurements().forEach(measurement -> drop(connection, measurement,
                        SupplyTimeSeriesMeasurements.PREFIX_TAG, prefix));
            }
        }
        writtenCups.clear();
        writtenPrefixes.clear();
    }

    private void write(String measurement, String tag, String value) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            connection.write(Point.measurement(measurement)
                    .time(TIME_MILLIS, TimeUnit.MILLISECONDS)
                    .tag(tag, value)
                    .addField("value", 1.0)
                    .build());
        }
    }

    private static void drop(InfluxDB connection, String measurement, String tag, String value) {
        connection.query(new Query(String.format("DROP SERIES FROM \"%s\" WHERE \"%s\" = '%s'",
                measurement, tag, value.replace("\\", "\\\\").replace("'", "\\'"))));
    }
}
