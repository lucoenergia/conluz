package org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge;

import org.influxdb.InfluxDB;
import org.influxdb.InfluxDBException;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;
import org.lucoenergia.conluz.domain.admin.supply.delete.MeasurementPurge;
import org.lucoenergia.conluz.domain.admin.supply.delete.PurgeSupplyTimeSeriesRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@Repository
public class PurgeSupplyTimeSeriesRepositoryInflux implements PurgeSupplyTimeSeriesRepository {

    private final InfluxDbConnectionManager influxDbConnectionManager;

    public PurgeSupplyTimeSeriesRepositoryInflux(InfluxDbConnectionManager influxDbConnectionManager) {
        this.influxDbConnectionManager = influxDbConnectionManager;
    }

    /**
     * {@code DROP SERIES} rather than {@code DELETE}: it also removes the tag value from the index, so the runbook's
     * listing of orphaned tag values no longer shows a purged one. Nothing is logged here: the caller logs a failure
     * with the supply id, and an InfluxDB error may quote the statement, which carries the CUPS or the prefix.
     */
    @Override
    public List<MeasurementPurge> purge(SupplySeriesKeys keys, Set<SupplyTimeSeriesSource> sources) {
        List<MeasurementPurge> purges = new ArrayList<>();
        for (SupplyTimeSeriesSource source : sources.isEmpty()
                ? EnumSet.noneOf(SupplyTimeSeriesSource.class) : EnumSet.copyOf(sources)) {
            String condition = condition(keys, source);
            for (String measurement : SupplyTimeSeriesMeasurements.BY_SOURCE.get(source)) {
                purges.add(purge(measurement, source, condition));
            }
        }
        return purges;
    }

    private MeasurementPurge purge(String measurement, SupplyTimeSeriesSource source, String condition) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            QueryResult result = connection.query(new Query(
                    String.format("DROP SERIES FROM \"%s\" WHERE %s", measurement, condition)));
            if (hasError(result)) {
                throw new InfluxDBException("The statement was answered with an error");
            }
            return MeasurementPurge.purged(measurement, source);
        } catch (RuntimeException e) {
            return MeasurementPurge.failed(measurement, source, e.getClass().getSimpleName());
        }
    }

    private static boolean hasError(QueryResult result) {
        return result.hasError()
                || (result.getResults() != null && result.getResults().stream().anyMatch(QueryResult.Result::hasError));
    }

    private static String condition(SupplySeriesKeys keys, SupplyTimeSeriesSource source) {
        if (source == SupplyTimeSeriesSource.SHELLY) {
            if (!keys.hasPrefix()) {
                throw new IllegalArgumentException("The supply has no Shelly prefix to purge");
            }
            return String.format("\"%s\" = '%s'", SupplyTimeSeriesMeasurements.PREFIX_TAG, quote(keys.prefix()));
        }
        String forms = keys.hasCupsForms() ? regexLiteral(keys.cupsRoot()) + "(..)?" : regexLiteral(keys.cupsRoot());
        return String.format("\"%s\" =~ /^(?i)%s$/", SupplyTimeSeriesMeasurements.CUPS_TAG, forms);
    }

    /**
     * Escapes every ASCII punctuation character, which RE2 then reads literally; this covers the {@code /} that would
     * otherwise end the InfluxQL regular expression.
     */
    static String regexLiteral(String value) {
        StringBuilder literal = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            if (c < 128 && !Character.isLetterOrDigit(c) && c > ' ') {
                literal.append('\\');
            }
            literal.append(c);
        }
        return literal.toString();
    }

    private static String quote(String value) {
        return value.replace("\\", "\\\\").replace("'", "\\'");
    }
}
