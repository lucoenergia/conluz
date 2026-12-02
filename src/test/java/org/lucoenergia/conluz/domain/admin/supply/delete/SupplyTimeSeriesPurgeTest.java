package org.lucoenergia.conluz.domain.admin.supply.delete;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource.DATADIS_CONSUMPTION;
import static org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource.DATADIS_PRODUCTION;
import static org.lucoenergia.conluz.domain.admin.supply.delete.SupplyTimeSeriesSource.SHELLY;

class SupplyTimeSeriesPurgeTest {

    private static final Set<SupplyTimeSeriesSource> ALL = EnumSet.allOf(SupplyTimeSeriesSource.class);

    @Test
    @DisplayName("SUP-023 no source failed: COMPLETE with no failed source")
    void noFailureIsComplete() {
        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.COMPLETE, List.of()),
                SupplyTimeSeriesPurge.of(ALL, Set.of()));
    }

    @Test
    @DisplayName("SUP-023 nothing was due, every tag value being used by another supply: COMPLETE")
    void nothingDueIsComplete() {
        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.COMPLETE, List.of()),
                SupplyTimeSeriesPurge.of(Set.of(), Set.of()));
    }

    @Test
    @DisplayName("SUP-023 some due sources failed and another was purged: PARTIAL, naming the failed ones in order")
    void someFailedIsPartial() {
        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.PARTIAL, List.of(DATADIS_CONSUMPTION, SHELLY)),
                SupplyTimeSeriesPurge.of(ALL, EnumSet.of(SHELLY, DATADIS_CONSUMPTION)));
    }

    @Test
    @DisplayName("SUP-023 every due source failed: FAILED, even when a source was not due")
    void everyDueFailedIsFailed() {
        Set<SupplyTimeSeriesSource> datadis = EnumSet.of(DATADIS_CONSUMPTION, DATADIS_PRODUCTION);

        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.FAILED,
                        List.of(DATADIS_CONSUMPTION, DATADIS_PRODUCTION)),
                SupplyTimeSeriesPurge.of(datadis, datadis));
        assertEquals(new SupplyTimeSeriesPurge(SupplyTimeSeriesPurgeOutcome.FAILED, List.of(SHELLY)),
                SupplyTimeSeriesPurge.of(EnumSet.of(SHELLY), EnumSet.of(SHELLY)));
    }

    @Test
    void aSourceThatWasNotDueCannotHaveFailed() {
        assertThrows(IllegalArgumentException.class,
                () -> SupplyTimeSeriesPurge.of(EnumSet.of(DATADIS_CONSUMPTION), EnumSet.of(SHELLY)));
    }
}
