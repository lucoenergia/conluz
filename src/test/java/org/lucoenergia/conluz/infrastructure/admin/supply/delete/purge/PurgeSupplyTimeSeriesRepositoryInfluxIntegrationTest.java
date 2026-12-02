package org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.delete.MeasurementPurge;
import org.lucoenergia.conluz.domain.admin.supply.delete.PurgeSupplyTimeSeriesRepository;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplySeriesKeys;
import org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

/**
 * Against a real InfluxDB: which tag values a purge removes from each measurement keyed by supply, and that a failure
 * in one measurement leaves the others purged. Every test keeps a second supply's points in the same measurements.
 */
class PurgeSupplyTimeSeriesRepositoryInfluxIntegrationTest extends BaseIntegrationTest {

    private static final String ROOT = "ES0021000000000001AB";
    private static final String OTHER_ROOT = "ES0021000000000002AB";
    private static final Set<SupplyTimeSeriesSource> ALL = EnumSet.allOf(SupplyTimeSeriesSource.class);
    private static final Set<SupplyTimeSeriesSource> DATADIS =
            EnumSet.of(SupplyTimeSeriesSource.DATADIS_CONSUMPTION, SupplyTimeSeriesSource.DATADIS_PRODUCTION);

    @Autowired
    private PurgeSupplyTimeSeriesRepository repository;
    @Autowired
    private SupplyTimeSeriesInfluxFixture fixture;

    @AfterEach
    void clear() {
        fixture.clearAll();
    }

    @Test
    @DisplayName("SUP-022 a 20-character code purges itself and every 22-character form that starts with it, in any case")
    void purgesEveryFormOfAShortCode() {
        List<String> forms = List.of(ROOT, ROOT + "0F", ROOT + "1P", ROOT.toLowerCase() + "0f");
        forms.forEach(fixture::writeCupsEverywhere);
        List<String> kept = List.of(OTHER_ROOT, OTHER_ROOT + "0F", ROOT + "0", ROOT + "0F1", "X" + ROOT + "0F");
        kept.forEach(fixture::writeCupsEverywhere);

        List<MeasurementPurge> purges = repository.purge(keys(ROOT, null), DATADIS);

        assertEquals(6, purges.size());
        assertTrue(purges.stream().noneMatch(MeasurementPurge::isFailed));
        for (String measurement : fixture.datadisMeasurements()) {
            assertEquals(Set.copyOf(kept), fixture.cupsValues(measurement), measurement);
        }
    }

    @Test
    @DisplayName("SUP-022 a 22-character code purges its 20-character form and the other suffixes of the same point")
    void purgesEveryFormOfAFullCode() {
        List<String> forms = List.of(ROOT + "0F", ROOT, ROOT + "1P");
        forms.forEach(fixture::writeCupsEverywhere);
        fixture.writeCupsEverywhere(OTHER_ROOT + "0F");

        List<MeasurementPurge> purges = repository.purge(keys(ROOT + "0F", null), DATADIS);

        assertTrue(purges.stream().noneMatch(MeasurementPurge::isFailed));
        for (String measurement : fixture.datadisMeasurements()) {
            assertEquals(Set.of(OTHER_ROOT + "0F"), fixture.cupsValues(measurement), measurement);
        }
    }

    @Test
    @DisplayName("SUP-022 a code stored before SUP-006 purges only itself, in any case, with its punctuation read literally")
    void purgesALegacyCodeExactly() {
        String legacy = "es-0021/1.ab+";
        fixture.writeCupsEverywhere(legacy);
        fixture.writeCupsEverywhere(legacy.toUpperCase());
        fixture.writeCupsEverywhere("es-0021/1.ab+0F");
        fixture.writeCupsEverywhere("es-0021/1xab+");

        List<MeasurementPurge> purges = repository.purge(keys(legacy, null), DATADIS);

        assertTrue(purges.stream().noneMatch(MeasurementPurge::isFailed));
        for (String measurement : fixture.datadisMeasurements()) {
            assertEquals(Set.of("es-0021/1.ab+0F", "es-0021/1xab+"), fixture.cupsValues(measurement), measurement);
        }
    }

    @Test
    @DisplayName("SUP-022 the Shelly measurements are purged under the prefix exactly, and nothing else is touched")
    void purgesThePrefixExactly() {
        String prefix = "shelly/it's-" + UUID.randomUUID();
        fixture.writePrefixEverywhere(prefix);
        fixture.writePrefixEverywhere(prefix + "x");
        fixture.writePrefixEverywhere(prefix.toUpperCase());
        fixture.writeCupsEverywhere(ROOT);

        List<MeasurementPurge> purges = repository.purge(keys(ROOT, prefix), EnumSet.of(SupplyTimeSeriesSource.SHELLY));

        assertEquals(List.of(
                MeasurementPurge.purged("shelly_consumption_kw", SupplyTimeSeriesSource.SHELLY),
                MeasurementPurge.purged("shelly_consumption_kwh", SupplyTimeSeriesSource.SHELLY)), purges);
        for (String measurement : fixture.shellyMeasurements()) {
            assertEquals(Set.of(prefix + "x", prefix.toUpperCase()), fixture.prefixValues(measurement), measurement);
        }
        for (String measurement : fixture.datadisMeasurements()) {
            assertEquals(Set.of(ROOT), fixture.cupsValues(measurement), measurement);
        }
    }

    @Test
    @DisplayName("SUP-022 every measurement of every source is purged, each reported in source order")
    void reportsEveryMeasurementOfEverySource() {
        String prefix = "shelly-" + UUID.randomUUID();
        fixture.writeCupsEverywhere(ROOT + "0F");
        fixture.writePrefixEverywhere(prefix);

        List<MeasurementPurge> purges = repository.purge(keys(ROOT + "0F", prefix), ALL);

        assertEquals(List.of(
                "datadis_consumption_kwh", "datadis_consumption_kwh_month", "datadis_consumption_kwh_year",
                "datadis_production_kwh", "datadis_production_kwh_month", "datadis_production_kwh_year",
                "shelly_consumption_kw", "shelly_consumption_kwh"),
                purges.stream().map(MeasurementPurge::measurement).toList());
        assertTrue(purges.stream().noneMatch(MeasurementPurge::isFailed));
        fixture.datadisMeasurements().forEach(m -> assertEquals(Set.of(), fixture.cupsValues(m), m));
        fixture.shellyMeasurements().forEach(m -> assertEquals(Set.of(), fixture.prefixValues(m), m));
    }

    @Test
    @DisplayName("SUP-023 a measurement that fails is reported by its exception type, and the others are still purged")
    void reportsAFailedMeasurementAndPurgesTheOthers() {
        fixture.writeCupsEverywhere(ROOT);
        fixture.writeCupsEverywhere(OTHER_ROOT);
        failStatementsOn("datadis_consumption_kwh_month");

        List<MeasurementPurge> purges = repository.purge(keys(ROOT, null), DATADIS);

        assertEquals(List.of(MeasurementPurge.failed("datadis_consumption_kwh_month",
                        SupplyTimeSeriesSource.DATADIS_CONSUMPTION, "RuntimeException")),
                purges.stream().filter(MeasurementPurge::isFailed).toList());
        for (String measurement : fixture.datadisMeasurements()) {
            Set<String> expected = measurement.equals("datadis_consumption_kwh_month")
                    ? Set.of(ROOT, OTHER_ROOT) : Set.of(OTHER_ROOT);
            assertEquals(expected, fixture.cupsValues(measurement), measurement);
        }
    }

    @Test
    @DisplayName("SUP-023 a statement InfluxDB answers with an error in its result is reported as failed")
    void reportsAnErrorAnsweredByInfluxDb() {
        fixture.writeCupsEverywhere(ROOT);
        doAnswer(invocation -> {
            InfluxDB real = (InfluxDB) invocation.callRealMethod();
            InfluxDB connection = spy(real);
            // InfluxDB answers this statement with an error inside a successful response, which the client returns.
            doAnswer(query -> real.query(new Query("DROP SERIES FROM \"x\" WHERE time > now()")))
                    .when(connection).query(argThat(q -> q != null && isPurgeOf("datadis_production_kwh", q)));
            return connection;
        }).when(influxDbConnectionManagerSpy).getConnection();

        List<MeasurementPurge> purges = repository.purge(keys(ROOT, null),
                EnumSet.of(SupplyTimeSeriesSource.DATADIS_PRODUCTION));

        assertEquals(List.of("datadis_production_kwh"),
                purges.stream().filter(MeasurementPurge::isFailed).map(MeasurementPurge::measurement).toList());
        assertEquals(Set.of(ROOT), fixture.cupsValues("datadis_production_kwh"));
    }

    private void failStatementsOn(String measurement) {
        doAnswer(invocation -> {
            InfluxDB connection = spy((InfluxDB) invocation.callRealMethod());
            doThrow(new RuntimeException("refused " + ROOT)).when(connection)
                    .query(argThat(q -> q != null && isPurgeOf(measurement, q)));
            return connection;
        }).when(influxDbConnectionManagerSpy).getConnection();
    }

    /**
     * The purge's statement, not the fixture's: the fixture removes its values by equality.
     */
    private static boolean isPurgeOf(String measurement, Query query) {
        return query.getCommand().startsWith("DROP SERIES FROM \"" + measurement + "\"")
                && query.getCommand().contains("=~");
    }

    private static SupplySeriesKeys keys(String code, String prefix) {
        return new SupplySeriesKeys(SupplyId.of(UUID.randomUUID()), code, prefix);
    }
}
