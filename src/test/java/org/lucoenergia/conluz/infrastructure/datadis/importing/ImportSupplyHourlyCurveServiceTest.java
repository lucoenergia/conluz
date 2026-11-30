package org.lucoenergia.conluz.infrastructure.datadis.importing;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisMonthlyAggregationRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.aggregate.DatadisYearlyAggregationRepository;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileFormat;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveWriteException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.ImportSupplyHourlyCurveService;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.SupplyHourlyCurveImport;
import org.lucoenergia.conluz.domain.consumption.datadis.persist.PersistDatadisConsumptionRepository;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.production.datadis.DatadisProduction;
import org.lucoenergia.conluz.domain.production.datadis.PersistDatadisProductionRepository;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionMonthlyAggregationRepository;
import org.lucoenergia.conluz.domain.production.datadis.aggregate.DatadisProductionYearlyAggregationRepository;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.admin.user.auth.throttle.LogCapture;
import org.lucoenergia.conluz.infrastructure.production.datadis.DatadisProductionMapper;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder.MADRID;
import static org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder.file;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The import's orchestration over mocked ports: what it stores, what it re-aggregates, and what it logs when a port
 * fails. The file spans December 2023 and January 2024, two months of two years.
 */
class ImportSupplyHourlyCurveServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-20T09:30:00Z");
    private static final LocalDate FIRST_DAY = LocalDate.of(2023, 12, 30);
    private static final LocalDate LAST_DAY = LocalDate.of(2024, 1, 2);

    private final GetSupplyRepository getSupplyRepository = mock(GetSupplyRepository.class);
    private final GetPlantRepository getPlantRepository = mock(GetPlantRepository.class);
    private final ZoneResolver zoneResolver = mock(ZoneResolver.class);
    private final PersistDatadisConsumptionRepository persistConsumption = mock(PersistDatadisConsumptionRepository.class);
    private final PersistDatadisProductionRepository persistProduction = mock(PersistDatadisProductionRepository.class);
    private final DatadisMonthlyAggregationRepository monthlyConsumption = mock(DatadisMonthlyAggregationRepository.class);
    private final DatadisYearlyAggregationRepository yearlyConsumption = mock(DatadisYearlyAggregationRepository.class);
    private final DatadisProductionMonthlyAggregationRepository monthlyProduction =
            mock(DatadisProductionMonthlyAggregationRepository.class);
    private final DatadisProductionYearlyAggregationRepository yearlyProduction =
            mock(DatadisProductionYearlyAggregationRepository.class);

    private final ImportSupplyHourlyCurveService service = new ImportSupplyHourlyCurveServiceImpl(
            getSupplyRepository, getPlantRepository, zoneResolver, Clock.fixed(NOW, ZoneOffset.UTC),
            persistConsumption, persistProduction, new DatadisProductionMapper(), monthlyConsumption,
            yearlyConsumption, monthlyProduction, yearlyProduction);

    private final Supply supply = SupplyMother.random().withCommunity(CommunityMother.random().build()).build();
    private final String cups = supply.getCode();

    @BeforeEach
    void setUp() {
        when(getSupplyRepository.findById(SupplyId.of(supply.getId()))).thenReturn(Optional.of(supply));
        when(zoneResolver.resolveZoneIdForSupply(supply.getId())).thenReturn(MADRID);
        when(getPlantRepository.findSupplyCodesByCommunity(supply.getCommunity().getId()))
                .thenReturn(Set.of("ES0031000000000000AA0F"));
    }

    @Test
    @DisplayName("HCU-003 every touched month is re-aggregated, then every touched year, and no production for a supply without a plant")
    void touchedMonthsThenYearsAreReaggregated() {
        SupplyHourlyCurveImport stored = importFile();

        InOrder order = inOrder(monthlyConsumption, yearlyConsumption);
        order.verify(monthlyConsumption).aggregateMonthlyConsumption(supply, Month.DECEMBER, 2023);
        order.verify(monthlyConsumption).aggregateMonthlyConsumption(supply, Month.JANUARY, 2024);
        order.verify(yearlyConsumption).aggregateYearlyConsumption(supply, 2023);
        order.verify(yearlyConsumption).aggregateYearlyConsumption(supply, 2024);
        verify(monthlyConsumption, times(2)).aggregateMonthlyConsumption(any(), any(), anyInt());
        verify(yearlyConsumption, times(2)).aggregateYearlyConsumption(any(), anyInt());
        verifyNoInteractions(persistProduction, monthlyProduction, yearlyProduction);

        assertThat(stored.startDate()).isEqualTo(OffsetDateTime.parse("2023-12-30T00:00:00+01:00"));
        assertThat(stored.endDate()).isEqualTo(OffsetDateTime.parse("2024-01-03T00:00:00+01:00"));
        assertThat(stored.hours()).isEqualTo(96);
    }

    @Test
    @DisplayName("HCU-001 the hours are stored month by month, every one of them once")
    void hoursAreStoredMonthByMonth() {
        importFile();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DatadisHourlyRecord<DatadisConsumption>>> written = ArgumentCaptor.forClass(List.class);
        verify(persistConsumption, times(2)).persistHourlyConsumptions(written.capture());
        assertThat(written.getAllValues()).extracting(List::size).containsExactly(48, 48);
    }

    @Test
    @DisplayName("HCU-003 DHI-003 a plant supply stores production then consumption with the surplus zeroed, and re-aggregates its production too")
    void aPlantSupplyStoresAndReaggregatesProduction() {
        when(getPlantRepository.findSupplyCodesByCommunity(supply.getCommunity().getId())).thenReturn(Set.of(cups));

        importFile();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DatadisHourlyRecord<DatadisProduction>>> productions = ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DatadisHourlyRecord<DatadisConsumption>>> consumptions = ArgumentCaptor.forClass(List.class);
        InOrder writes = inOrder(persistProduction, persistConsumption);
        writes.verify(persistProduction).persistHourlyProductions(productions.capture());
        writes.verify(persistConsumption).persistHourlyConsumptions(consumptions.capture());
        writes.verify(persistProduction).persistHourlyProductions(productions.capture());
        writes.verify(persistConsumption).persistHourlyConsumptions(consumptions.capture());
        for (int month = 0; month < 2; month++) {
            assertThat(productions.getAllValues().get(month)).extracting(DatadisHourlyRecord::instant)
                    .containsExactlyElementsOf(consumptions.getAllValues().get(month).stream()
                            .map(DatadisHourlyRecord::instant).toList());
            assertThat(consumptions.getAllValues().get(month))
                    .allSatisfy(record -> assertThat(record.record().getSurplusEnergyKWh()).isZero());
        }

        InOrder order = inOrder(monthlyProduction, yearlyProduction);
        order.verify(monthlyProduction).aggregateMonthlyProduction(supply, Month.DECEMBER, 2023);
        order.verify(monthlyProduction).aggregateMonthlyProduction(supply, Month.JANUARY, 2024);
        order.verify(yearlyProduction).aggregateYearlyProduction(supply, 2023);
        order.verify(yearlyProduction).aggregateYearlyProduction(supply, 2024);
    }

    @Test
    @DisplayName("HCU-005 a failing re-aggregation does not fail the import, the rest still run, and it is logged at ERROR with the supply id and periods but no CUPS, not even in an exception")
    void aFailingReaggregationIsLoggedWithoutTheCups() {
        doThrow(new IllegalStateException("query failed: SELECT SUM(*) WHERE cups = '" + cups + "'"))
                .when(monthlyConsumption).aggregateMonthlyConsumption(supply, Month.DECEMBER, 2023);

        try (LogCapture logs = LogCapture.of(ImportSupplyHourlyCurveServiceImpl.class)) {
            SupplyHourlyCurveImport stored = importFile();

            assertThat(stored.hours()).isEqualTo(96);
            verify(monthlyConsumption).aggregateMonthlyConsumption(supply, Month.JANUARY, 2024);
            verify(yearlyConsumption).aggregateYearlyConsumption(supply, 2023);
            verify(yearlyConsumption).aggregateYearlyConsumption(supply, 2024);
            assertThat(logs.all()).filteredOn(event -> event.getLevel() == Level.ERROR).singleElement()
                    .satisfies(event -> assertThat(event.getFormattedMessage())
                            .startsWith("Re-aggregation after an hourly curve import failed for supply "
                                    + supply.getId())
                            .contains("monthly consumption 2023-12")
                            .contains("touched months [2023-12, 2024-01], touched years [2023, 2024]"));
            assertNoCups(logs.all());
        }
    }

    @Test
    @DisplayName("HCU-AE-2 a failing write answers a storage failure with no detail, re-aggregates nothing, and logs the months stored and the month failed but no CUPS")
    void aFailingWriteIsAStorageFailure() {
        // December is stored, January fails.
        doNothing().doThrow(new IllegalStateException("write failed for cups=" + cups))
                .when(persistConsumption).persistHourlyConsumptions(anyList());

        try (LogCapture logs = LogCapture.of(ImportSupplyHourlyCurveServiceImpl.class)) {
            assertThatThrownBy(this::importFile)
                    .isInstanceOf(HourlyCurveWriteException.class)
                    .hasNoCause()
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain(cups));

            assertThat(logs.all()).filteredOn(event -> event.getLevel() == Level.ERROR).singleElement()
                    .satisfies(event -> assertThat(event.getFormattedMessage()).isEqualTo(
                            "Storing an hourly curve file failed for supply " + supply.getId()
                                    + ": months stored [2023-12], month failed 2024-01 ("
                                    + IllegalStateException.class.getName() + ")"));
            assertNoCups(logs.all());
        }
        verify(persistConsumption, times(2)).persistHourlyConsumptions(anyList());
        verify(monthlyConsumption, never()).aggregateMonthlyConsumption(any(), any(), anyInt());
        verify(yearlyConsumption, never()).aggregateYearlyConsumption(any(), anyInt());
    }

    private SupplyHourlyCurveImport importFile() {
        return service.importFile(SupplyId.of(supply.getId()), HourlyCurveFileFormat.EDISTRIBUCION,
                file(cups).days(FIRST_DAY, LAST_DAY).bytes());
    }

    /**
     * Neither the message of any event nor the message or stack trace of an exception attached to it carries the
     * CUPS, in either of its forms.
     */
    private void assertNoCups(List<ILoggingEvent> events) {
        String shortForm = cups.substring(0, 20);
        for (ILoggingEvent event : events) {
            List<String> texts = new ArrayList<>(List.of(event.getFormattedMessage()));
            for (IThrowableProxy proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
                texts.add(String.valueOf(proxy.getMessage()));
                for (StackTraceElementProxy element : proxy.getStackTraceElementProxyArray()) {
                    texts.add(element.getSTEAsString());
                }
            }
            assertThat(texts).allSatisfy(text -> assertThat(text).doesNotContain(shortForm));
        }
    }
}
