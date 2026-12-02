package org.lucoenergia.conluz.domain.admin.supply.delete;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.delete.DeleteSupplyServiceImpl;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource.DATADIS_CONSUMPTION;
import static org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource.DATADIS_PRODUCTION;
import static org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource.SHELLY;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeleteSupplyServiceTest {

    private static final SupplyId ID = SupplyId.of(UUID.randomUUID());
    private static final String CODE = "ES0021000000000001AB0F";
    private static final String PREFIX = "shellypro3em-0123456789ab";
    private static final SupplySeriesKeys KEYS = new SupplySeriesKeys(ID, CODE, PREFIX);
    private static final Set<SupplyTimeSeriesSource> ALL = EnumSet.allOf(SupplyTimeSeriesSource.class);

    @Mock
    private DeleteSupplyRecordService deleteSupplyRecordService;
    @Mock
    private GetSupplyRepository getSupplyRepository;
    @Mock
    private PurgeSupplyTimeSeriesRepository purgeSupplyTimeSeriesRepository;

    private DeleteSupplyService service() {
        return new DeleteSupplyServiceImpl(deleteSupplyRecordService, getSupplyRepository,
                purgeSupplyTimeSeriesRepository);
    }

    @Test
    @DisplayName("SUP-022 SUP-023 every source purged: COMPLETE")
    void everySourcePurgedIsComplete() {
        givenTheDeletionCommits(KEYS, new SupplySeriesKeysInUse(false, false));
        when(purgeSupplyTimeSeriesRepository.purge(KEYS, ALL)).thenReturn(purges(Set.of()));

        assertEquals(new SupplyDeletion(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.COMPLETE, List.of())),
                service().delete(ID));
    }

    @Test
    @DisplayName("SUP-023 one consumption measurement fails: PARTIAL with DATADIS_CONSUMPTION, one ERROR naming the "
            + "supply and the measurement and neither the CUPS nor the prefix, and no retry")
    void oneFailedConsumptionMeasurementIsPartial() {
        givenTheDeletionCommits(KEYS, new SupplySeriesKeysInUse(false, false));
        when(purgeSupplyTimeSeriesRepository.purge(KEYS, ALL))
                .thenReturn(purges(Set.of("datadis_consumption_kwh_month")));

        List<ILoggingEvent> events;
        SupplyDeletion deletion;
        try (LogCapture logs = LogCapture.of(DeleteSupplyServiceImpl.class)) {
            deletion = service().delete(ID);
            events = logs.all();
        }

        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.PARTIAL, List.of(DATADIS_CONSUMPTION)),
                deletion.purge());
        verify(purgeSupplyTimeSeriesRepository, times(1)).purge(any(), any());
        assertEquals(1, events.size());
        ILoggingEvent error = events.get(0);
        assertEquals(Level.ERROR, error.getLevel());
        assertTrue(error.getFormattedMessage().contains(ID.getId().toString()));
        assertTrue(error.getFormattedMessage().contains("datadis_consumption_kwh_month"));
        assertCarriesNoKey(events);
    }

    @Test
    @DisplayName("SUP-023 every measurement fails: FAILED with every source that had something to purge")
    void everyFailedMeasurementIsFailed() {
        givenTheDeletionCommits(KEYS, new SupplySeriesKeysInUse(false, false));
        when(purgeSupplyTimeSeriesRepository.purge(KEYS, ALL)).thenReturn(purges(null));

        try (LogCapture logs = LogCapture.of(DeleteSupplyServiceImpl.class)) {
            assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.FAILED,
                    List.of(DATADIS_CONSUMPTION, DATADIS_PRODUCTION, SHELLY)), service().delete(ID).purge());
            assertEquals(8, logs.all().size());
            assertCarriesNoKey(logs.all());
        }
    }

    @Test
    @DisplayName("SUP-023 a supply without a prefix whose Datadis measurements all fail is FAILED with the Datadis "
            + "sources only")
    void withoutAPrefixOnlyTheDatadisSourcesCanFail() {
        SupplySeriesKeys keys = new SupplySeriesKeys(ID, CODE, null);
        givenTheDeletionCommits(keys, new SupplySeriesKeysInUse(false, false));
        Set<SupplyTimeSeriesSource> datadis = EnumSet.of(DATADIS_CONSUMPTION, DATADIS_PRODUCTION);
        when(purgeSupplyTimeSeriesRepository.purge(keys, datadis)).thenReturn(purges(null).subList(0, 6));

        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.FAILED,
                List.of(DATADIS_CONSUMPTION, DATADIS_PRODUCTION)), service().delete(ID).purge());
    }

    @Test
    @DisplayName("SUP-022 a code and a prefix another supply still uses are not purged, and the outcome is COMPLETE")
    void tagValuesInUseAreSkipped() {
        givenTheDeletionCommits(KEYS, new SupplySeriesKeysInUse(true, true));

        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.COMPLETE, List.of()),
                service().delete(ID).purge());
        verifyNoInteractions(purgeSupplyTimeSeriesRepository);
    }

    @Test
    @DisplayName("SUP-022 only the code in use is skipped: the Shelly measurements are still purged")
    void onlyTheTagValueInUseIsSkipped() {
        givenTheDeletionCommits(KEYS, new SupplySeriesKeysInUse(true, false));
        when(purgeSupplyTimeSeriesRepository.purge(KEYS, EnumSet.of(SHELLY))).thenReturn(List.of(
                MeasurementPurge.purged("shelly_consumption_kw", SHELLY),
                MeasurementPurge.purged("shelly_consumption_kwh", SHELLY)));

        assertEquals(SupplyTimeSeriesPurgeOutcome.COMPLETE, service().delete(ID).purge().outcome());
    }

    @Test
    @DisplayName("SUP-023 when the check of the tag values in use fails, nothing is purged and every due source is "
            + "reported as failed")
    void aFailedInUseCheckPurgesNothing() {
        when(deleteSupplyRecordService.delete(ID)).thenReturn(KEYS);
        when(getSupplyRepository.findSeriesKeysInUse(KEYS)).thenThrow(new IllegalStateException("down " + CODE));

        try (LogCapture logs = LogCapture.of(DeleteSupplyServiceImpl.class)) {
            assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.FAILED,
                    List.of(DATADIS_CONSUMPTION, DATADIS_PRODUCTION, SHELLY)), service().delete(ID).purge());
            assertEquals(1, logs.all().size());
            assertCarriesNoKey(logs.all());
        }
        verifyNoInteractions(purgeSupplyTimeSeriesRepository);
    }

    @Test
    @DisplayName("SUP-023 a purge that throws is reported as failed for every due source, never thrown")
    void aPurgeThatThrowsIsReportedAsFailed() {
        givenTheDeletionCommits(KEYS, new SupplySeriesKeysInUse(false, false));
        when(purgeSupplyTimeSeriesRepository.purge(KEYS, ALL)).thenThrow(new IllegalStateException("down " + PREFIX));

        assertEquals(SupplyTimeSeriesPurgeOutcome.FAILED, service().delete(ID).purge().outcome());
    }

    @Test
    @DisplayName("SUP-022 a refused deletion purges nothing")
    void aRefusedDeletionPurgesNothing() {
        when(deleteSupplyRecordService.delete(ID)).thenThrow(new SupplyHasPlantsException(ID));

        assertThrows(SupplyHasPlantsException.class, () -> service().delete(ID));

        verifyNoInteractions(getSupplyRepository, purgeSupplyTimeSeriesRepository);
    }

    private void givenTheDeletionCommits(SupplySeriesKeys keys, SupplySeriesKeysInUse inUse) {
        when(deleteSupplyRecordService.delete(ID)).thenReturn(keys);
        when(getSupplyRepository.findSeriesKeysInUse(keys)).thenReturn(inUse);
    }

    /**
     * One entry per measurement of every source, those in {@code failed} failed; every one failed when it is null.
     */
    private static List<MeasurementPurge> purges(Set<String> failed) {
        List<Object[]> measurements = List.of(
                new Object[]{"datadis_consumption_kwh", DATADIS_CONSUMPTION},
                new Object[]{"datadis_consumption_kwh_month", DATADIS_CONSUMPTION},
                new Object[]{"datadis_consumption_kwh_year", DATADIS_CONSUMPTION},
                new Object[]{"datadis_production_kwh", DATADIS_PRODUCTION},
                new Object[]{"datadis_production_kwh_month", DATADIS_PRODUCTION},
                new Object[]{"datadis_production_kwh_year", DATADIS_PRODUCTION},
                new Object[]{"shelly_consumption_kw", SHELLY},
                new Object[]{"shelly_consumption_kwh", SHELLY});
        return measurements.stream()
                .map(m -> failed == null || failed.contains((String) m[0])
                        ? MeasurementPurge.failed((String) m[0], (SupplyTimeSeriesSource) m[1], "InfluxDBException")
                        : MeasurementPurge.purged((String) m[0], (SupplyTimeSeriesSource) m[1]))
                .toList();
    }

    private static void assertCarriesNoKey(List<ILoggingEvent> events) {
        for (ILoggingEvent event : events) {
            String text = event.getFormattedMessage();
            assertTrue(!text.contains(CODE) && !text.contains(CODE.substring(0, 20)) && !text.contains(PREFIX), text);
            assertEquals(null, event.getThrowableProxy());
        }
    }
}
